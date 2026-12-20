package com.mailpilot.common.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * {@link FileStorage} in an S3-compatible object store such as MinIO, with path-style addressing
 * ({@code <endpoint>/<bucket>/<object>}) and AWS Signature Version 4, on the JDK's own HTTP client.
 *
 * <p>An upload is first written to a local temporary file, to check the size limit and compute the
 * SHA-256 that signs the request; the object only appears once it is completely uploaded. Every
 * service keeps its objects under its own prefix ({@code content/media/2026/12/<uuid>.png}).
 */
public class S3FileStorage implements FileStorage {

    private static final Pattern PREFIX = Pattern.compile("^([a-z0-9][a-z0-9-]{0,39})?$");
    private static final Pattern BUCKET = Pattern.compile("^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$");
    private static final String EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    private static final DateTimeFormatter AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(2);
    private static final Duration UPLOAD_TIMEOUT = Duration.ofMinutes(30);
    private static final int BUFFER = 64 * 1024;

    private final URI endpoint;
    private final String region;
    private final String bucket;
    private final String accessKey;
    private final String secretKey;
    private final String prefix;
    private final long maxBytes;
    private final Clock clock;
    private final HttpClient http;
    private volatile boolean bucketReady;

    public S3FileStorage(
            String endpoint,
            String region,
            String bucket,
            String accessKey,
            String secretKey,
            String prefix,
            long maxBytes,
            Clock clock) {
        if (endpoint == null || endpoint.isBlank()) {
            throw new IllegalArgumentException("Set mailpilot.storage.s3.endpoint, for example http://localhost:9000");
        }
        if (bucket == null || !BUCKET.matcher(bucket).matches()) {
            throw new IllegalArgumentException("mailpilot.storage.s3.bucket is not a valid bucket name");
        }
        if (accessKey == null || accessKey.isBlank() || secretKey == null || secretKey.isBlank()) {
            throw new IllegalArgumentException("Set mailpilot.storage.s3.access-key and secret-key");
        }
        String p = prefix == null ? "" : prefix;
        if (!PREFIX.matcher(p).matches()) {
            throw new IllegalArgumentException(
                    "mailpilot.storage.s3.prefix must be lower-case letters, digits and dashes");
        }
        URI uri = URI.create(endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint);
        if (uri.getHost() == null || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            throw new IllegalArgumentException("mailpilot.storage.s3.endpoint must be an http(s) address");
        }
        this.endpoint = uri;
        this.region = region == null || region.isBlank() ? "us-east-1" : region;
        this.bucket = bucket;
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        this.prefix = p;
        this.maxBytes = maxBytes;
        this.clock = clock;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public StoredFile store(String area, String originalName, InputStream content) {
        if (area == null || !LocalFileStorage.AREA.matcher(area).matches()) {
            throw new IllegalArgumentException("Storage area must match " + LocalFileStorage.AREA.pattern());
        }
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(ZoneOffset.UTC));
        String ext = LocalFileStorage.extensionOf(originalName);
        String key = "%s/%04d/%02d/%s%s".formatted(area, now.getYear(), now.getMonthValue(), UUID.randomUUID(), ext);
        Path temp = null;
        try {
            temp = Files.createTempFile("mailpilot-upload-", ".part");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            long size = copyLimited(content, temp, sha);
            String hash = HexFormat.of().formatHex(sha.digest());
            ensureBucket();
            HttpRequest.Builder put = signed("PUT", objectPath(key), hash)
                    .timeout(UPLOAD_TIMEOUT)
                    .PUT(HttpRequest.BodyPublishers.ofFile(temp));
            String type = contentType(ext);
            if (type != null) {
                put.header("Content-Type", type);
            }
            HttpResponse<String> res = send(put.build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                throw failure("Cannot store file in area " + area, res);
            }
            return new StoredFile(key, size, hash);
        } catch (IOException e) {
            throw new StorageException("Cannot store file in area " + area, e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            deleteQuietly(temp);
        }
    }

    @Override
    public Optional<InputStream> open(String key) {
        HttpRequest req = signed("GET", objectPath(key), EMPTY_SHA256).GET().build();
        HttpResponse<InputStream> res = send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() == 200) {
            return Optional.of(res.body());
        }
        closeQuietly(res.body());
        if (res.statusCode() == 404) {
            return Optional.empty();
        }
        throw new StorageException("Cannot read stored file (file storage answered " + res.statusCode() + ")");
    }

    @Override
    public boolean exists(String key) {
        return head(objectPath(key));
    }

    @Override
    public boolean delete(String key) {
        String path = objectPath(key);
        if (!head(path)) {
            return false;
        }
        HttpRequest req = signed("DELETE", path, EMPTY_SHA256).DELETE().build();
        HttpResponse<String> res = send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 204 && res.statusCode() != 200) {
            throw failure("Cannot delete stored file", res);
        }
        return true;
    }

    /** Creates the bucket the first time something is stored, if it is not there yet. */
    private void ensureBucket() {
        if (bucketReady) {
            return;
        }
        synchronized (this) {
            if (bucketReady) {
                return;
            }
            String path = "/" + bucket;
            if (!head(path)) {
                HttpRequest req = signed("PUT", path, EMPTY_SHA256)
                        .PUT(HttpRequest.BodyPublishers.noBody())
                        .build();
                HttpResponse<String> res = send(req, HttpResponse.BodyHandlers.ofString());
                // 409: someone else created it meanwhile
                if (res.statusCode() != 200 && res.statusCode() != 409) {
                    throw failure("Cannot create the storage bucket " + bucket, res);
                }
            }
            bucketReady = true;
        }
    }

    private boolean head(String path) {
        HttpRequest req = signed("HEAD", path, EMPTY_SHA256)
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<Void> res = send(req, HttpResponse.BodyHandlers.discarding());
        if (res.statusCode() == 200) {
            return true;
        }
        if (res.statusCode() == 404) {
            return false;
        }
        throw new StorageException("File storage answered " + res.statusCode()
                + (res.statusCode() == 403 ? ": check the access key and secret key" : ""));
    }

    /** Only keys this storage made are accepted, so a key can never reach another service's objects. */
    String objectPath(String key) {
        if (key == null || !LocalFileStorage.KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Not a storage key");
        }
        return "/" + bucket + "/" + (prefix.isEmpty() ? key : prefix + "/" + key);
    }

    private <T> HttpResponse<T> send(HttpRequest req, HttpResponse.BodyHandler<T> handler) {
        try {
            return http.send(req, handler);
        } catch (ConnectException | HttpTimeoutException e) {
            throw new StorageException("Cannot reach the file storage at " + endpoint, e);
        } catch (IOException e) {
            throw new StorageException("File storage request failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException("Interrupted while talking to the file storage", e);
        }
    }

    /** A request to {@code path} (already URI-safe: keys and bucket names hold no reserved characters), signed with SigV4. */
    HttpRequest.Builder signed(String method, String path, String payloadSha256) {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(ZoneOffset.UTC));
        String amzDate = AMZ_DATE.format(now);
        String day = DATE.format(now);
        String host = endpoint.getPort() < 0 ? endpoint.getHost() : endpoint.getHost() + ":" + endpoint.getPort();
        String basePath = endpoint.getRawPath() == null ? "" : endpoint.getRawPath();
        String canonicalPath = basePath + path;
        String signedHeaders = "host;x-amz-content-sha256;x-amz-date";
        String canonicalRequest = method + "\n" + canonicalPath + "\n" + "\n"
                + "host:" + host + "\n"
                + "x-amz-content-sha256:" + payloadSha256 + "\n"
                + "x-amz-date:" + amzDate + "\n"
                + "\n" + signedHeaders + "\n" + payloadSha256;
        String scope = day + "/" + region + "/s3/aws4_request";
        String toSign = "AWS4-HMAC-SHA256\n" + amzDate + "\n" + scope + "\n" + sha256Hex(canonicalRequest);
        byte[] key = hmac(("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8), day);
        key = hmac(key, region);
        key = hmac(key, "s3");
        key = hmac(key, "aws4_request");
        String signature = HexFormat.of().formatHex(hmac(key, toSign));
        return HttpRequest.newBuilder(URI.create(endpoint.getScheme() + "://" + host + canonicalPath))
                .timeout(REQUEST_TIMEOUT)
                .header("x-amz-content-sha256", payloadSha256)
                .header("x-amz-date", amzDate)
                .header(
                        "Authorization",
                        "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + scope + ", SignedHeaders=" + signedHeaders
                                + ", Signature=" + signature);
    }

    private static StorageException failure(String what, HttpResponse<String> res) {
        String code = extract(res.body(), "Code");
        return new StorageException(
                what + " (file storage answered " + res.statusCode() + (code == null ? "" : " " + code) + ")");
    }

    private static String extract(String xml, String tag) {
        if (xml == null) {
            return null;
        }
        int start = xml.indexOf("<" + tag + ">");
        int end = xml.indexOf("</" + tag + ">");
        return start < 0 || end < start ? null : xml.substring(start + tag.length() + 2, end);
    }

    private static String contentType(String ext) {
        return switch (ext.toLowerCase(Locale.ROOT)) {
            case ".png" -> "image/png";
            case ".jpg", ".jpeg" -> "image/jpeg";
            case ".gif" -> "image/gif";
            case ".webp" -> "image/webp";
            case ".svg" -> "image/svg+xml";
            case ".csv" -> "text/csv";
            case ".xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case ".pdf" -> "application/pdf";
            default -> null;
        };
    }

    private long copyLimited(InputStream in, Path temp, MessageDigest sha) throws IOException {
        byte[] buf = new byte[BUFFER];
        long total = 0;
        try (OutputStream out = Files.newOutputStream(temp)) {
            int n;
            while ((n = in.read(buf)) >= 0) {
                total += n;
                if (total > maxBytes) {
                    throw new StorageException.TooLarge(maxBytes);
                }
                sha.update(buf, 0, n);
                out.write(buf, 0, n);
            }
        }
        return total;
    }

    private static String sha256Hex(String s) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) {
            // nothing to do
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // a leftover temporary file is harmless
        }
    }
}
