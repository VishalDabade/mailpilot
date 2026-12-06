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
 * Local development only (reference tools/dev-token). Creates the RSA key pair in .tools/dev-keys
 * (git-ignored) and signs access tokens with the claim contract of plan section 9.2.
 *
 * <pre>
 * java tools/dev-token/DevToken.java keys
 * java tools/dev-token/DevToken.java token --tenant &lt;uuid&gt; --perms hello.greeting.create,hello.greeting.view [--ws &lt;uuid&gt;] [--user &lt;uuid&gt;] [--type TENANT|PLATFORM]
 * </pre>
 *
 * Run from the repository root. Needs only the JDK.
 */
public class DevToken {

    private static final Path KEY_DIR = Path.of(".tools", "dev-keys");
    private static final Path PRIVATE_KEY = KEY_DIR.resolve("jwt-private.pem");
    private static final Path PUBLIC_KEY = KEY_DIR.resolve("jwt-public.pem");
    private static final String ISSUER = "http://localhost:9083";

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            usage();
            return;
        }
        switch (args[0]) {
            case "keys" -> keys();
            case "token" -> System.out.println(token(args));
            default -> usage();
        }
    }

    private static void usage() {
        System.err.println("Usage: DevToken keys | token --tenant <uuid> --perms a,b [--ws <uuid>] [--user <uuid>] [--type TENANT|PLATFORM] [--ttl seconds] [--iss issuer]");
    }

    private static void keys() throws Exception {
        if (Files.exists(PRIVATE_KEY) && Files.exists(PUBLIC_KEY)) {
            System.out.println("Keys already exist in " + KEY_DIR.toAbsolutePath());
            return;
        }
        Files.createDirectories(KEY_DIR);
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        Files.writeString(PRIVATE_KEY, pem("PRIVATE KEY", pair.getPrivate().getEncoded()));
        Files.writeString(PUBLIC_KEY, pem("PUBLIC KEY", pair.getPublic().getEncoded()));
        System.out.println("Wrote " + PRIVATE_KEY.toAbsolutePath() + " and " + PUBLIC_KEY.toAbsolutePath());
    }

    private static String token(String[] args) throws Exception {
        String tenant = null;
        String user = UUID.randomUUID().toString();
        String type = "TENANT";
        List<String> perms = new ArrayList<>();
        List<String> ws = new ArrayList<>();
        long ttl = 900;
        String iss = ISSUER;
        for (int i = 1; i < args.length - 1; i += 2) {
            switch (args[i]) {
                case "--tenant" -> tenant = UUID.fromString(args[i + 1]).toString();
                case "--user" -> user = UUID.fromString(args[i + 1]).toString();
                case "--type" -> type = args[i + 1];
                case "--perms" -> perms.addAll(List.of(args[i + 1].split(",")));
                case "--ws" -> ws.add(UUID.fromString(args[i + 1]).toString());
                case "--ttl" -> ttl = Long.parseLong(args[i + 1]);
                case "--iss" -> iss = args[i + 1].replace("\"", "");
                default -> throw new IllegalArgumentException("Unknown option " + args[i]);
            }
        }
        long now = Instant.now().getEpochSecond();
        StringBuilder claims = new StringBuilder("{")
                .append("\"iss\":\"").append(iss).append("\",")
                .append("\"sub\":\"").append(user).append("\",")
                .append("\"jti\":\"").append(UUID.randomUUID()).append("\",")
                .append("\"iat\":").append(now).append(",")
                .append("\"exp\":").append(now + ttl).append(",")
                .append("\"user_type\":\"").append(type).append("\",")
                .append("\"name\":\"Dev User\",")
                .append("\"roles\":[],")
                .append("\"perms\":").append(jsonArray(perms)).append(",")
                .append("\"perm_scopes\":[],")
                .append("\"ws\":").append(jsonArray(ws));
        if (tenant != null) {
            claims.append(",\"tenant_id\":\"").append(tenant).append("\"");
        }
        claims.append("}");

        String header = b64("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = b64(claims.toString().getBytes(StandardCharsets.UTF_8));
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(privateKey());
        signer.update((header + "." + payload).getBytes(StandardCharsets.US_ASCII));
        return header + "." + payload + "." + b64(signer.sign());
    }

    private static PrivateKey privateKey() throws Exception {
        if (!Files.exists(PRIVATE_KEY)) {
            throw new IllegalStateException("No dev keys. Run: java tools/dev-token/DevToken.java keys");
        }
        String body = Files.readString(PRIVATE_KEY)
                .replaceAll("-----[A-Z ]+-----", "")
                .replaceAll("\\s", "");
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(body)));
    }

    private static String pem(String type, byte[] der) {
        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der);
        return "-----BEGIN " + type + "-----\n" + body + "\n-----END " + type + "-----\n";
    }

    private static String b64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String jsonArray(List<String> values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(values.get(i).replace("\"", "")).append('"');
        }
        return sb.append(']').toString();
    }
}
