import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * LOCAL DEVELOPMENT ONLY: signs access tokens like identity-service will, until its sign-in exists (F-02).
 * JDK only, no build needed. Run from the repository root:
 *
 * <pre>
 *   java tools/dev-token/DevToken.java --init                      # once: creates .tools/dev-keys/*.pem
 *   java tools/dev-token/DevToken.java --perms system.monitoring.view
 *   java tools/dev-token/DevToken.java --perms audience.contact.view,campaign.campaign.view@OWN --roles "Campaign manager"
 * </pre>
 *
 * Prints only the token, so it can be captured: {@code TOKEN=$(java tools/dev-token/DevToken.java ...)}.
 * The keys live in the git-ignored .tools folder and must never be used outside a developer machine.
 */
public class DevToken {

    static final Path KEYS = Path.of(".tools", "dev-keys");
    static final Path PRIVATE = KEYS.resolve("jwt-private.pem");
    static final Path PUBLIC = KEYS.resolve("jwt-public.pem");

    public static void main(String[] args) throws Exception {
        String user = UUID.randomUUID().toString();
        String issuer = "http://localhost:9081"; // identity-service's issuer, so dev tokens and real ones are interchangeable
        String name = "Dev User";
        String email = "dev@mailpilot.local";
        boolean init = false;
        long ttlMinutes = 60;
        List<String> perms = new ArrayList<>();
        List<String> scopes = new ArrayList<>();
        List<String> roles = new ArrayList<>();

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--init" -> init = true;
                case "--user" -> user = args[++i];
                case "--name" -> name = args[++i];
                case "--email" -> email = args[++i];
                case "--issuer" -> issuer = args[++i];
                case "--ttl" -> ttlMinutes = Long.parseLong(args[++i]);
                case "--perms" -> {
                    // "code@OWN" limits the permission to the user's own records (perm_scopes claim)
                    for (String p : args[++i].split(",")) {
                        String code = p.trim();
                        if (code.endsWith("@OWN")) {
                            scopes.add(code);
                            code = code.substring(0, code.length() - 4);
                        }
                        perms.add(code);
                    }
                }
                case "--roles" -> roles.addAll(List.of(args[++i].split(",")));
                default -> {
                    System.err.println("Unknown option " + args[i]);
                    System.exit(2);
                }
            }
        }

        if (init || !Files.exists(PRIVATE)) {
            createKeys();
            if (init) {
                return;
            }
        }
        UUID.fromString(user);

        long now = Instant.now().getEpochSecond();
        StringBuilder payload = new StringBuilder("{");
        field(payload, "sub", user);
        field(payload, "iss", issuer);
        payload.append("\"iat\":").append(now).append(",\"exp\":").append(now + ttlMinutes * 60).append(',');
        field(payload, "jti", UUID.randomUUID().toString());
        field(payload, "name", name);
        field(payload, "email", email);
        array(payload, "roles", roles);
        payload.append(',');
        array(payload, "perms", perms);
        payload.append(',');
        array(payload, "perm_scopes", scopes);
        payload.append('}');

        String header = b64("{\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"dev\"}".getBytes(StandardCharsets.UTF_8));
        String body = b64(payload.toString().getBytes(StandardCharsets.UTF_8));
        Signature rsa = Signature.getInstance("SHA256withRSA");
        rsa.initSign(readPrivateKey());
        rsa.update((header + "." + body).getBytes(StandardCharsets.US_ASCII));
        System.out.println(header + "." + body + "." + b64(rsa.sign()));
    }

    static void createKeys() throws Exception {
        if (Files.exists(PRIVATE) && Files.exists(PUBLIC)) {
            System.err.println("Dev keys already exist in " + KEYS.toAbsolutePath());
            return;
        }
        Files.createDirectories(KEYS);
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair pair = gen.generateKeyPair();
        Files.writeString(PRIVATE, pem("PRIVATE KEY", pair.getPrivate().getEncoded()));
        Files.writeString(PUBLIC, pem("PUBLIC KEY", pair.getPublic().getEncoded()));
        System.err.println("Created dev keys in " + KEYS.toAbsolutePath());
    }

    static PrivateKey readPrivateKey() throws Exception {
        String base64 = Files.readString(PRIVATE)
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
    }

    static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der)
                + "\n-----END " + type + "-----\n";
    }

    static String b64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static void field(StringBuilder json, String key, String value) {
        json.append('"').append(key).append("\":\"").append(escape(value)).append("\",");
    }

    static void array(StringBuilder json, String key, List<String> values) {
        json.append('"').append(key).append("\":[");
        for (int i = 0; i < values.size(); i++) {
            json.append(i == 0 ? "" : ",").append('"').append(escape(values.get(i).trim())).append('"');
        }
        json.append(']');
    }

    static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
