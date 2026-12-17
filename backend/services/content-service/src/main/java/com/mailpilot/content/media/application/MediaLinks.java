package com.mailpilot.content.media.application;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Public image links: {@code <public-url>/media/<id>/<variant>/<signature>/<name>}. The signature (HMAC-SHA256
 * of id and variant) makes links impossible to guess or to change into another image's; the name at the
 * end is only there to read well and is ignored. Variant {@code o} is the image, {@code t} its thumbnail.
 */
@Component
public class MediaLinks {

    public static final String ORIGINAL = "o";
    public static final String THUMBNAIL = "t";

    private static final int SIGNATURE_LENGTH = 22;

    private final MediaProperties props;
    private final SecretKeySpec key;

    public MediaLinks(MediaProperties props) {
        this.props = props;
        this.key = new SecretKeySpec(props.linkSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public String url(UUID id, String variant, String fileName) {
        return props.publicUrl() + "/media/" + id + "/" + variant + "/" + sign(id, variant) + "/" + fileName;
    }

    public boolean valid(UUID id, String variant, String signature) {
        if (signature == null || signature.length() != SIGNATURE_LENGTH) {
            return false;
        }
        return MessageDigest.isEqual(
                sign(id, variant).getBytes(StandardCharsets.US_ASCII), signature.getBytes(StandardCharsets.US_ASCII));
    }

    String sign(UUID id, String variant) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            byte[] digest = mac.doFinal((id + "/" + variant).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(digest)
                    .substring(0, SIGNATURE_LENGTH);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A name safe in a link: letters, digits and dashes, with the extension. */
    public static String fileName(String name, String extension) {
        String base = name.replaceAll("\\.[A-Za-z0-9]{1,5}$", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (base.isEmpty()) {
            base = "image";
        }
        if (base.length() > 60) {
            base = base.substring(0, 60).replaceAll("-+$", "");
        }
        return base + "." + extension;
    }
}
