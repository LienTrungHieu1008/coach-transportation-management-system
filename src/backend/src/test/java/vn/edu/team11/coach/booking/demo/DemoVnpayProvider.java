package vn.edu.team11.coach.booking.demo;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

final class DemoVnpayProvider implements AutoCloseable {
    static final String MERCHANT = "DEMO0001";
    static final String SECRET = "synthetic-demo-only-not-a-merchant-secret";
    private static final String[] REQUEST_FIELDS = {"vnp_RequestId","vnp_Version","vnp_Command","vnp_TmnCode","vnp_TxnRef","vnp_TransactionDate","vnp_CreateDate","vnp_IpAddr","vnp_OrderInfo"};
    private static final String[] RESPONSE_FIELDS = {"vnp_ResponseId","vnp_Command","vnp_ResponseCode","vnp_Message","vnp_TmnCode","vnp_TxnRef","vnp_Amount","vnp_BankCode","vnp_PayDate","vnp_TransactionNo","vnp_TransactionType","vnp_TransactionStatus","vnp_OrderInfo","vnp_PromotionCode","vnp_PromotionAmount"};
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private final HttpServer server;
    private final java.util.concurrent.ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final Map<String, Map<String,String>> checkouts = new ConcurrentHashMap<>();
    private final Map<String, Map<String,String>> controls = new ConcurrentHashMap<>();
    private final PaymentApiDemo.DemoClock clock;
    private final String key;
    private final URI publicUrl;
    private final URI apiUrl;

    DemoVnpayProvider(PaymentApiDemo.DemoClock clock, String key, int port, URI publicUrl, URI apiUrl) throws IOException {
        this.clock=clock; this.key=key; this.publicUrl=publicUrl; this.apiUrl=apiUrl;
        server=HttpServer.create(new InetSocketAddress("0.0.0.0",port),0);
        server.setExecutor(executor);
        server.createContext("/checkout", e -> handle(e, this::checkout));
        server.createContext("/control", e -> handle(e, this::control));
        server.createContext("/query", e -> handle(e, this::query));
        server.start();
    }
    URI publicUrl() { return publicUrl; }
    URI apiUrl() { return apiUrl; }
    int port() { return server.getAddress().getPort(); }
    @FunctionalInterface private interface Handler { void run(HttpExchange exchange) throws Exception; }
    private void handle(HttpExchange e, Handler handler) {
        try { handler.run(e); }
        catch (Exception failure) {
            try { respond(e,400,Map.of("code","INVALID_DEMO_REQUEST")); }
            catch (IOException ignored) { /* Client disconnected. */ }
        } finally { e.close(); }
    }
    private void checkout(HttpExchange e) throws Exception {
        if (!"GET".equals(e.getRequestMethod())) { respond(e,405,Map.of()); return; }
        var fields=new TreeMap<String,String>();
        for (String pair:e.getRequestURI().getRawQuery().split("&")) {
            String[] parts=pair.split("=",2);
            String name=URLDecoder.decode(parts[0],StandardCharsets.UTF_8);
            if (fields.put(name,URLDecoder.decode(parts[1],StandardCharsets.UTF_8))!=null) throw new IllegalArgumentException();
        }
        String hash=fields.remove("vnp_SecureHash");
        if (!constantEquals(sign(encoded(fields)),hash)) throw new IllegalArgumentException();
        checkouts.put(fields.get("vnp_TxnRef"),Map.copyOf(fields));
        respond(e,200,Map.of("mode","HTTP_SIMULATOR","reference",fields.get("vnp_TxnRef"),"amount",fields.get("vnp_Amount")));
    }
    private void control(HttpExchange e) throws Exception {
        if (!"POST".equals(e.getRequestMethod())) { respond(e,405,Map.of()); return; }
        if (!constantEquals(key,e.getRequestHeaders().getFirst("X-Demo-Key"))) { respond(e,403,Map.of()); return; }
        Map<String,String> c=json.readValue(e.getRequestBody(),new TypeReference<>(){});
        String ref=c.get("reference");
        if (!checkouts.containsKey(ref)) throw new IllegalArgumentException();
        String outcome=c.getOrDefault("outcome","unknown");
        if (!java.util.Set.of("success","failure","cancel","unknown").contains(outcome)) throw new IllegalArgumentException();
        controls.put(ref,Map.copyOf(c));
        String delivery=c.getOrDefault("delivery","send");
        if (!java.util.Set.of("drop","send","duplicate").contains(delivery)) throw new IllegalArgumentException();
        if (delivery.equals("drop")) { respond(e,200,Map.of("delivery","dropped","reference",ref)); return; }
        var fields=result(ref,c,false);
        if ("true".equals(c.get("badSignature"))) fields.put("vnp_SecureHash","0".repeat(128));
        var request=HttpRequest.newBuilder(apiUrl.resolve("/api/v1/payments/vnpay/ipn?"+encoded(fields)))
                .timeout(Duration.ofSeconds(5)).GET().build();
        String first=http.send(request,HttpResponse.BodyHandlers.ofString()).body();
        String second=delivery.equals("duplicate")?http.send(request,HttpResponse.BodyHandlers.ofString()).body():"";
        respond(e,200,Map.of("first",first,"duplicate",second,"reference",ref));
    }
    private void query(HttpExchange e) throws Exception {
        if (!"POST".equals(e.getRequestMethod())) { respond(e,405,Map.of()); return; }
        Map<String,String> request=json.readValue(e.getRequestBody(),new TypeReference<>(){});
        if (!constantEquals(sign(joined(request,REQUEST_FIELDS)),request.get("vnp_SecureHash"))) throw new IllegalArgumentException();
        String ref=request.get("vnp_TxnRef");
        if (!checkouts.containsKey(ref)) { respond(e,200,Map.of("vnp_ResponseCode","91")); return; }
        Map<String,String> c=controls.getOrDefault(ref,Map.of("outcome","unknown"));
        String mode=c.getOrDefault("query","normal");
        if (mode.equals("timeout")) Thread.sleep(1500); // Deliberate network fault in the HTTP simulator only.
        if (mode.equals("error")) { respond(e,503,Map.of()); return; }
        if (mode.equals("malformed")) { respond(e,200,Map.of("invalid","response")); return; }
        respond(e,200,result(ref,c,true));
    }
    private TreeMap<String,String> result(String ref,Map<String,String> c,boolean query) {
        var out=new TreeMap<String,String>();
        String outcome=c.getOrDefault("outcome","unknown");
        out.put("vnp_TmnCode",MERCHANT); out.put("vnp_TxnRef",ref);
        out.put("vnp_Amount",c.getOrDefault("amount",checkouts.get(ref).get("vnp_Amount")));
        out.put("vnp_ResponseCode",query||outcome.equals("success")||outcome.equals("unknown")?"00":outcome.equals("cancel")?"24":"51");
        out.put("vnp_TransactionStatus",outcome.equals("success")?"00":outcome.equals("unknown")?"01":"02");
        out.put("vnp_TransactionNo",c.getOrDefault("transactionNo",Long.toString(1L+Integer.toUnsignedLong(ref.hashCode()))));
        out.put("vnp_PayDate",DATE.format(clock.instant()));
        if (query) {
            out.put("vnp_ResponseId",java.util.UUID.randomUUID().toString());out.put("vnp_Command","querydr");
            out.put("vnp_Message","Demo response");out.put("vnp_TransactionType","01");out.put("vnp_OrderInfo","Demo payment");
        }
        out.put("vnp_SecureHash",sign(query?joined(out,RESPONSE_FIELDS):encoded(out)));
        return out;
    }
    private void respond(HttpExchange e,int status,Object body) throws IOException {
        byte[] bytes=json.writeValueAsBytes(body);
        e.getResponseHeaders().set("Content-Type","application/json");e.getResponseHeaders().set("Cache-Control","no-store");
        e.sendResponseHeaders(status,bytes.length);e.getResponseBody().write(bytes);
    }
    private static String joined(Map<String,String> fields,String[] keys) {
        return Arrays.stream(keys).map(k->fields.getOrDefault(k,"")).collect(Collectors.joining("|"));
    }
    private static String encoded(Map<String,String> fields) {
        return fields.entrySet().stream().map(e->URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)+"="+
                URLEncoder.encode(e.getValue(),StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
    }
    private static String sign(String value) {
        try {
            var mac=Mac.getInstance("HmacSHA512");mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8),"HmacSHA512"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException failure) { throw new IllegalStateException(failure); }
    }
    private static boolean constantEquals(String expected,String actual) {
        return actual!=null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),actual.getBytes(StandardCharsets.UTF_8));
    }
    @Override public void close() { server.stop(0);executor.close(); }
}
