package com.kasa.estate_management.media;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * Turns an uploaded JPEG or PNG into a clean web JPEG and a thumbnail. The file type is decided by the
 * bytes, the picture is turned upright, and everything else in the file (location, camera, owner) is dropped
 * because the output is built from the pixels alone.
 */
public final class ImageProcessor {

    public record Processed(byte[] full, byte[] thumb, int width, int height) {}

    public static class BadImageException extends IllegalArgumentException {
        public BadImageException(String message) {
            super(message);
        }
    }

    static final int FULL_EDGE = 1600;
    static final int THUMB_EDGE = 480;
    static final int MAX_DECODE_EDGE = 3200;
    static final int MIN_EDGE = 200;
    static final long MAX_SOURCE_PIXELS = 100_000_000L;

    private ImageProcessor() {}

    public static Processed process(byte[] data) {
        if (data == null || data.length == 0) {
            throw new BadImageException("The file is empty");
        }
        boolean jpeg = isJpeg(data);
        if (!jpeg && !isPng(data)) {
            throw new BadImageException("Only JPEG or PNG photos are accepted");
        }

        BufferedImage upright = orient(decode(data), jpeg ? exifOrientation(data) : 1);
        BufferedImage full = fit(upright, FULL_EDGE);
        BufferedImage thumb = fit(full, THUMB_EDGE);
        return new Processed(encode(full, 0.82f), encode(thumb, 0.78f), full.getWidth(), full.getHeight());
    }

    private static boolean isJpeg(byte[] d) {
        return d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF;
    }

    private static boolean isPng(byte[] d) {
        int[] signature = {0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        if (d.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if ((d[i] & 0xFF) != signature[i]) {
                return false;
            }
        }
        return true;
    }

    /** Reads the size from the header first, so an enormous image is refused before any memory is spent on it. */
    private static BufferedImage decode(byte[] data) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new BadImageException("The file could not be read as a picture");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, false, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < MIN_EDGE || height < MIN_EDGE) {
                    throw new BadImageException("The photo is too small (at least " + MIN_EDGE + " x " + MIN_EDGE + " pixels)");
                }
                if ((long) width * height > MAX_SOURCE_PIXELS) {
                    throw new BadImageException("The photo is too large (more than 100 megapixels)");
                }
                ImageReadParam param = reader.getDefaultReadParam();
                int step = Math.max(1, (int) Math.ceil(Math.max(width, height) / (double) MAX_DECODE_EDGE));
                if (step > 1) {
                    param.setSourceSubsampling(step, step, 0, 0);
                }
                return reader.read(0, param);
            } finally {
                reader.dispose();
            }
        } catch (BadImageException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new BadImageException("The file could not be read as a picture");
        }
    }

    /** Phones store pictures sideways and note the turn in the metadata. Only the three plain turns are applied. */
    private static BufferedImage orient(BufferedImage src, int orientation) {
        if (orientation != 3 && orientation != 6 && orientation != 8) {
            return src;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = orientation != 3;
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);

        AffineTransform at = new AffineTransform();
        if (orientation == 3) {
            at.translate(w, h);
            at.rotate(Math.PI);
        } else if (orientation == 6) {
            at.translate(h, 0);
            at.rotate(Math.PI / 2);
        } else {
            at.translate(0, w);
            at.rotate(3 * Math.PI / 2);
        }

        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.drawImage(src, at, null);
        g.dispose();
        return out;
    }

    /** Scales down (never up) so the longest side is at most maxEdge, halving first for a cleaner result. */
    static BufferedImage fit(BufferedImage src, int maxEdge) {
        int w = src.getWidth();
        int h = src.getHeight();
        double scale = Math.min(1.0, maxEdge / (double) Math.max(w, h));
        int tw = Math.max(1, (int) Math.round(w * scale));
        int th = Math.max(1, (int) Math.round(h * scale));
        if (tw == w && th == h && src.getType() == BufferedImage.TYPE_INT_RGB) {
            return src;
        }
        BufferedImage current = src;
        while (current.getWidth() / 2 >= tw && current.getHeight() / 2 >= th) {
            current = draw(current, current.getWidth() / 2, current.getHeight() / 2);
        }
        return draw(current, tw, th);
    }

    private static BufferedImage draw(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    private static byte[] encode(BufferedImage image, float quality) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, null), param);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("The photo could not be saved", e);
        } finally {
            writer.dispose();
        }
    }

    // ---- reading the turn noted in a JPEG's EXIF block; anything odd means "no turn" ----

    static int exifOrientation(byte[] d) {
        try {
            if (d.length < 12 || u8(d, 0) != 0xFF || u8(d, 1) != 0xD8) {
                return 1;
            }
            int pos = 2;
            while (pos + 4 <= d.length) {
                if (u8(d, pos) != 0xFF) {
                    return 1;
                }
                int marker = u8(d, pos + 1);
                if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                    pos += 2;
                    continue;
                }
                if (marker == 0xDA || marker == 0xD9) {
                    return 1;
                }
                int length = (u8(d, pos + 2) << 8) | u8(d, pos + 3);
                if (length < 2 || pos + 2 + length > d.length) {
                    return 1;
                }
                if (marker == 0xE1 && length >= 16 && isExifHeader(d, pos + 4)) {
                    return readOrientation(d, pos + 10, pos + 2 + length);
                }
                pos += 2 + length;
            }
        } catch (RuntimeException e) {
            return 1;
        }
        return 1;
    }

    private static boolean isExifHeader(byte[] d, int at) {
        return d[at] == 'E' && d[at + 1] == 'x' && d[at + 2] == 'i' && d[at + 3] == 'f' && d[at + 4] == 0 && d[at + 5] == 0;
    }

    private static int readOrientation(byte[] d, int tiff, int end) {
        boolean little;
        if (u8(d, tiff) == 'I' && u8(d, tiff + 1) == 'I') {
            little = true;
        } else if (u8(d, tiff) == 'M' && u8(d, tiff + 1) == 'M') {
            little = false;
        } else {
            return 1;
        }
        if (u16(d, tiff + 2, little) != 42) {
            return 1;
        }
        long ifd = u32(d, tiff + 4, little);
        if (ifd < 8 || ifd > end - tiff - 2) {
            return 1;
        }
        int p = tiff + (int) ifd;
        int count = u16(d, p, little);
        for (int i = 0; i < count; i++) {
            int entry = p + 2 + i * 12;
            if (entry + 12 > end) {
                return 1;
            }
            if (u16(d, entry, little) == 0x0112) {
                int type = u16(d, entry + 2, little);
                int value = u16(d, entry + 8, little);
                return (type == 3 && value >= 1 && value <= 8) ? value : 1;
            }
        }
        return 1;
    }

    private static int u8(byte[] d, int i) {
        return d[i] & 0xFF;
    }

    private static int u16(byte[] d, int i, boolean little) {
        return little ? (u8(d, i + 1) << 8) | u8(d, i) : (u8(d, i) << 8) | u8(d, i + 1);
    }

    private static long u32(byte[] d, int i, boolean little) {
        long a = u16(d, i, little);
        long b = u16(d, i + 2, little);
        return little ? (b << 16) | a : (a << 16) | b;
    }
}
