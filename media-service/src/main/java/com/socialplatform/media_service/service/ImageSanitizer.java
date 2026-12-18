package com.socialplatform.media_service.service;

import com.socialplatform.media_service.exception.MediaExceptions.InvalidMediaException;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Iterator;

/**
 * OWASP File Upload Cheat Sheet'e göre yüklenen görseller:
 * <ol>
 *   <li>İstemcinin bildirdiği Content-Type/uzantıya değil, dosyanın <b>magic byte</b>'larına göre tanınır (allowlist)</li>
 *   <li>Piksel boyutu decode edilmeden ÖNCE kontrol edilir (decompression bomb koruması)</li>
 *   <li>Tamamen yeniden kodlanır: EXIF/GPS gibi metadata ve görsele gömülü polyglot içerik atılır</li>
 * </ol>
 */
@Component
public class ImageSanitizer {

    public static final int MAX_DIMENSION = 8_000;
    public static final long MAX_PIXELS = 40_000_000L;

    public enum ImageType {
        JPEG("image/jpeg", "jpg"), PNG("image/png", "png");

        public final String contentType;
        public final String extension;

        ImageType(String contentType, String extension) {
            this.contentType = contentType;
            this.extension = extension;
        }
    }

    public record SanitizedImage(byte[] data, ImageType type, int width, int height) {}

    static {
        ImageIO.setUseCache(false); // diske geçici dosya yazma
    }

    public SanitizedImage sanitize(byte[] input) {
        String detected = detectFormat(input);
        if (detected == null) {
            throw new InvalidMediaException("Desteklenmeyen dosya türü. İzin verilenler: JPEG, PNG, GIF");
        }
        BufferedImage image = decodeSafely(input, detected);
        // GIF → PNG (animasyon ilk kare ile sınırlı); şeffaflık korunur
        ImageType target = detected.equals("jpeg") ? ImageType.JPEG : ImageType.PNG;
        if (target == ImageType.JPEG) {
            image = flattenToRgb(image);
        }
        byte[] out = encode(image, target);
        return new SanitizedImage(out, target, image.getWidth(), image.getHeight());
    }

    /** Dosya imzasına göre format; tanınmazsa null. */
    static String detectFormat(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "jpeg";
        }
        if (b.length >= 8 && Arrays.equals(Arrays.copyOf(b, 8),
                new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A})) {
            return "png";
        }
        if (b.length >= 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8'
                && (b[4] == '7' || b[4] == '9') && b[5] == 'a') {
            return "gif";
        }
        return null;
    }

    private BufferedImage decodeSafely(byte[] input, String format) {
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(input))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
            if (!readers.hasNext()) {
                throw new InvalidMediaException("Görsel okunamadı");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                if (w <= 0 || h <= 0 || w > MAX_DIMENSION || h > MAX_DIMENSION || (long) w * h > MAX_PIXELS) {
                    throw new InvalidMediaException("Görsel boyutları çok büyük (en fazla "
                            + MAX_DIMENSION + "px kenar, " + (MAX_PIXELS / 1_000_000) + " MP)");
                }
                BufferedImage image = reader.read(0);
                if (image == null) {
                    throw new InvalidMediaException("Görsel okunamadı");
                }
                return image;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof InvalidMediaException ime) {
                throw ime;
            }
            throw new InvalidMediaException("Görsel bozuk veya okunamıyor");
        }
    }

    private static BufferedImage flattenToRgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_RGB) {
            return src;
        }
        BufferedImage rgb = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, src.getWidth(), src.getHeight());
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }
        return rgb;
    }

    static byte[] encode(BufferedImage image, ImageType type) {
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream();
             ImageOutputStream ios = ImageIO.createImageOutputStream(bos)) {
            ImageWriter writer = ImageIO.getImageWritersByFormatName(type == ImageType.JPEG ? "jpeg" : "png").next();
            try {
                writer.setOutput(ios);
                ImageWriteParam param = writer.getDefaultWriteParam();
                if (type == ImageType.JPEG) {
                    param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    param.setCompressionQuality(0.88f);
                }
                // metadata = null → hiçbir EXIF/ICC/yorum bloğu yazılmaz
                writer.write(null, new IIOImage(image, null, null), param);
            } finally {
                writer.dispose();
            }
            ios.flush();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Görsel kodlanamadı", e);
        }
    }
}
