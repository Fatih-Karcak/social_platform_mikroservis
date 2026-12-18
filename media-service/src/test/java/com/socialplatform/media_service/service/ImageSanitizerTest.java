package com.socialplatform.media_service.service;

import com.socialplatform.media_service.exception.MediaExceptions.InvalidMediaException;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageSanitizerTest {

    private final ImageSanitizer sanitizer = new ImageSanitizer();

    private static byte[] image(String format, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    @Test
    void acceptsAndReencodesJpeg() throws Exception {
        var result = sanitizer.sanitize(image("jpg", 20, 10));
        assertThat(result.type()).isEqualTo(ImageSanitizer.ImageType.JPEG);
        assertThat(result.width()).isEqualTo(20);
        assertThat(ImageSanitizer.detectFormat(result.data())).isEqualTo("jpeg");
    }

    @Test
    void convertsGifToPng() throws Exception {
        var result = sanitizer.sanitize(image("gif", 5, 5));
        assertThat(result.type()).isEqualTo(ImageSanitizer.ImageType.PNG);
    }

    @Test
    void rejectsHtmlDisguisedAsImage() {
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> sanitizer.sanitize(html)).isInstanceOf(InvalidMediaException.class);
    }

    @Test
    void rejectsSvg() {
        byte[] svg = "<svg xmlns='http://www.w3.org/2000/svg' onload='alert(1)'/>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> sanitizer.sanitize(svg)).isInstanceOf(InvalidMediaException.class);
    }

    @Test
    void rejectsTruncatedImageWithValidMagicBytes() throws Exception {
        byte[] png = image("png", 10, 10);
        byte[] truncated = java.util.Arrays.copyOf(png, 20);
        assertThatThrownBy(() -> sanitizer.sanitize(truncated)).isInstanceOf(InvalidMediaException.class);
    }

    @Test
    void rejectsOversizedDimensionsBeforeDecoding() throws Exception {
        byte[] huge = image("png", ImageSanitizer.MAX_DIMENSION + 1, 1);
        assertThatThrownBy(() -> sanitizer.sanitize(huge))
                .isInstanceOf(InvalidMediaException.class)
                .hasMessageContaining("boyut");
    }

    @Test
    void sanitizesFilename() {
        assertThat(MediaService.sanitizeFilename("../../etc/passwd")).isEqualTo("passwd");
        assertThat(MediaService.sanitizeFilename("C:\\x\\a\"<b>.png")).isEqualTo("ab.png");
        assertThat(MediaService.sanitizeFilename(null)).isEqualTo("image");
    }
}
