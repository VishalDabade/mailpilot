package com.mailpilot.content.media.application;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Transparency;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

/**
 * Reads, checks, shrinks and writes images with the JDK alone. The type comes from the file's first bytes,
 * never from its name or the browser. Sizes are read before decoding, so a small file claiming a huge
 * picture is refused without using the memory. WebP is measured from its header only: the JDK cannot decode
 * it, so WebP images get no thumbnail and cannot be resized. SVG is never accepted (it can carry scripts).
 */
public final class ImageFiles {

    /** The longest side and the most pixels an image may have. */
    static final int MAX_SIDE = 10_000;

    static final long MAX_PIXELS = 40_000_000L;
    /** Thumbnails fit in a square this big. */
    static final int THUMB_SIDE = 400;

    private static final float JPEG_QUALITY = 0.88f;

    private ImageFiles() {}

    /** The kinds of image the library takes. */
    public enum Kind {
        JPEG("image/jpeg", "jpg", "jpeg"),
        PNG("image/png", "png", "png"),
        GIF("image/gif", "gif", "gif"),
        WEBP("image/webp", "webp", null);

        private final String contentType;
        private final String extension;
        private final String imageIoFormat;

        Kind(String contentType, String extension, String imageIoFormat) {
            this.contentType = contentType;
            this.extension = extension;
            this.imageIoFormat = imageIoFormat;
        }

        public String contentType() {
            return contentType;
        }

        public String extension() {
            return extension;
        }

        /** Whether the JDK can decode it: thumbnails and resizing need that. */
        public boolean decodable() {
            return imageIoFormat != null;
        }

        public static Kind ofContentType(String type) {
            return Arrays.stream(values())
                    .filter(k -> k.contentType.equals(type))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Not an image type: " + type));
        }
    }

    /**
     * What a file turned out to be.
     *
     * @param image the decoded first frame, or null for WebP
     */
    public record Inspected(Kind kind, int width, int height, boolean animated, BufferedImage image) {}

    /** A file that is not an image the library takes, with a message for the person who uploaded it. */
    public static final class NotAnImage extends Exception {

        private static final long serialVersionUID = 1L;

        private final String code;

        NotAnImage(String code, String message) {
            super(message, null, false, false);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    // ---- reading

    public static Inspected inspect(byte[] bytes) throws NotAnImage {
        Kind kind = sniff(bytes);
        if (kind == null) {
            throw new NotAnImage("UNSUPPORTED_TYPE", "Only JPG, PNG, GIF and WebP images can be uploaded");
        }
        if (kind == Kind.WEBP) {
            return webp(bytes);
        }
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(kind.imageIoFormat);
            if (!readers.hasNext()) {
                throw unreadable();
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, false, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                checkSize(width, height);
                boolean animated = kind == Kind.GIF && reader.getNumImages(true) > 1;
                BufferedImage image = reader.read(0);
                return new Inspected(kind, width, height, animated, image);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            throw unreadable();
        }
    }

    /** The image type from the first bytes, or null when it is none the library takes. */
    static Kind sniff(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff) {
            return Kind.JPEG;
        }
        if (b.length >= 8
                && (b[0] & 0xff) == 0x89
                && b[1] == 'P'
                && b[2] == 'N'
                && b[3] == 'G'
                && b[4] == 0x0d
                && b[5] == 0x0a
                && b[6] == 0x1a
                && b[7] == 0x0a) {
            return Kind.PNG;
        }
        if (b.length >= 6
                && b[0] == 'G'
                && b[1] == 'I'
                && b[2] == 'F'
                && b[3] == '8'
                && (b[4] == '7' || b[4] == '9')
                && b[5] == 'a') {
            return Kind.GIF;
        }
        if (b.length >= 16
                && b[0] == 'R'
                && b[1] == 'I'
                && b[2] == 'F'
                && b[3] == 'F'
                && b[8] == 'W'
                && b[9] == 'E'
                && b[10] == 'B'
                && b[11] == 'P') {
            return Kind.WEBP;
        }
        return null;
    }

    /** Size and animation from the WebP header (lossy VP8, lossless VP8L or extended VP8X). */
    private static Inspected webp(byte[] b) throws NotAnImage {
        if (b.length < 30) {
            throw unreadable();
        }
        String chunk = new String(b, 12, 4, java.nio.charset.StandardCharsets.US_ASCII);
        int width;
        int height;
        boolean animated = false;
        switch (chunk) {
            case "VP8 " -> {
                // frame tag (3 bytes) and start code 9d 01 2a, then 14-bit width and height
                if ((b[23] & 0xff) != 0x9d || (b[24] & 0xff) != 0x01 || (b[25] & 0xff) != 0x2a) {
                    throw unreadable();
                }
                width = ((b[26] & 0xff) | (b[27] & 0xff) << 8) & 0x3fff;
                height = ((b[28] & 0xff) | (b[29] & 0xff) << 8) & 0x3fff;
            }
            case "VP8L" -> {
                if ((b[20] & 0xff) != 0x2f) {
                    throw unreadable();
                }
                int bits = (b[21] & 0xff) | (b[22] & 0xff) << 8 | (b[23] & 0xff) << 16 | (b[24] & 0xff) << 24;
                width = (bits & 0x3fff) + 1;
                height = ((bits >> 14) & 0x3fff) + 1;
            }
            case "VP8X" -> {
                animated = (b[20] & 0x02) != 0;
                width = ((b[24] & 0xff) | (b[25] & 0xff) << 8 | (b[26] & 0xff) << 16) + 1;
                height = ((b[27] & 0xff) | (b[28] & 0xff) << 8 | (b[29] & 0xff) << 16) + 1;
            }
            default -> throw unreadable();
        }
        if (width <= 0 || height <= 0) {
            throw unreadable();
        }
        checkSize(width, height);
        return new Inspected(Kind.WEBP, width, height, animated, null);
    }

    private static void checkSize(int width, int height) throws NotAnImage {
        if (width > MAX_SIDE || height > MAX_SIDE || (long) width * height > MAX_PIXELS) {
            throw new NotAnImage(
                    "IMAGE_TOO_BIG",
                    "The picture is too big: at most " + MAX_SIDE + " pixels on a side and 40 megapixels");
        }
    }

    private static NotAnImage unreadable() {
        return new NotAnImage("UNREADABLE_IMAGE", "The file could not be read as an image; it may be damaged");
    }

    // ---- writing

    /** A thumbnail that fits in {@value #THUMB_SIDE} pixels: JPEG for photos, PNG otherwise (keeps transparency). */
    public static Written thumbnail(Inspected img) throws IOException {
        int w = img.width();
        int h = img.height();
        double scale = Math.min(1.0, (double) THUMB_SIDE / Math.max(w, h));
        int tw = Math.max(1, (int) Math.round(w * scale));
        int th = Math.max(1, (int) Math.round(h * scale));
        BufferedImage small = scale(img.image(), tw, th);
        return img.kind() == Kind.JPEG ? write(small, Kind.JPEG) : write(small, Kind.PNG);
    }

    /**
     * A copy {@code width} pixels wide, in proportion. JPEG stays JPEG; PNG and GIF become PNG (the JDK writes
     * GIFs with a poor palette).
     */
    public static Written resize(Inspected img, int width) throws IOException {
        int height = Math.max(1, (int) Math.round((double) img.height() * width / img.width()));
        BufferedImage scaled = scale(img.image(), width, height);
        return img.kind() == Kind.JPEG ? write(scaled, Kind.JPEG) : write(scaled, Kind.PNG);
    }

    /** Encoded image bytes and what they are. */
    public record Written(Kind kind, byte[] bytes, int width, int height) {}

    /** Halves the size step by step, then scales the rest, so shrinking a lot stays sharp. */
    static BufferedImage scale(BufferedImage source, int width, int height) {
        boolean alpha = source.getColorModel().getTransparency() != Transparency.OPAQUE;
        int type = alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage current = source;
        int w = source.getWidth();
        int h = source.getHeight();
        do {
            w = Math.max(width, w / 2);
            h = Math.max(height, h / 2);
            if (w < width * 2 && h < height * 2) {
                w = width;
                h = height;
            }
            BufferedImage next = new BufferedImage(w, h, type);
            Graphics2D g = next.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (!alpha) {
                    g.setColor(java.awt.Color.WHITE);
                    g.fillRect(0, 0, w, h);
                }
                g.drawImage(current, 0, 0, w, h, null);
            } finally {
                g.dispose();
            }
            current = next;
        } while (w != width || h != height);
        return current;
    }

    private static Written write(BufferedImage image, Kind kind) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (kind == Kind.JPEG) {
            BufferedImage rgb = image;
            if (image.getType() != BufferedImage.TYPE_INT_RGB) {
                rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = rgb.createGraphics();
                try {
                    g.setColor(java.awt.Color.WHITE);
                    g.fillRect(0, 0, image.getWidth(), image.getHeight());
                    g.drawImage(image, 0, 0, null);
                } finally {
                    g.dispose();
                }
            }
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
                writer.setOutput(ios);
                ImageWriteParam param = writer.getDefaultWriteParam();
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
                writer.write(null, new IIOImage(rgb, null, null), param);
            } finally {
                writer.dispose();
            }
        } else if (!ImageIO.write(image, kind.imageIoFormat, out)) {
            throw new IOException("No writer for " + kind);
        }
        return new Written(kind, out.toByteArray(), image.getWidth(), image.getHeight());
    }
}
