package com.kasa.estate_management.media;

import com.kasa.estate_management.media.ImageProcessor.BadImageException;
import com.kasa.estate_management.media.ImageProcessor.Processed;
import com.kasa.estate_management.support.TestImages;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageProcessorTest {

    @Test
    void aLargeJpegIsScaledDownAndGivenAThumbnail() throws Exception {
        Processed result = ImageProcessor.process(TestImages.jpeg(3000, 2000));

        assertThat(result.width()).isEqualTo(1600);
        assertThat(result.height()).isBetween(1066, 1067);
        assertThat(isJpeg(result.full())).isTrue();
        assertThat(isJpeg(result.thumb())).isTrue();
        assertThat(read(result.thumb()).getWidth()).isEqualTo(480);
        assertThat(result.thumb().length).isLessThan(result.full().length);
    }

    @Test
    void aSmallPhotoIsNotEnlarged() throws Exception {
        Processed result = ImageProcessor.process(TestImages.jpeg(800, 600));

        assertThat(result.width()).isEqualTo(800);
        assertThat(result.height()).isEqualTo(600);
        assertThat(read(result.full()).getWidth()).isEqualTo(800);
    }

    @Test
    void aTransparentPngBecomesAJpegOnAWhiteBackground() throws Exception {
        Processed result = ImageProcessor.process(TestImages.png(600, 400));

        assertThat(isJpeg(result.full())).isTrue();
        BufferedImage out = read(result.full());
        int top = out.getRGB(300, 50);
        int bottom = out.getRGB(300, 350);
        assertThat(red(top)).isGreaterThan(235);
        assertThat(green(top)).isGreaterThan(235);
        assertThat(blue(top)).isGreaterThan(235);
        assertThat(green(bottom)).isGreaterThan(100);
        assertThat(red(bottom)).isLessThan(90);
    }

    @Test
    void thePictureIsTurnedUprightAccordingToThePhonesOrientationNote() throws Exception {
        byte[] source = TestImages.twoHalves(600, 400); // left red, right blue

        // 6: the phone was held upright and the picture is stored on its side, turn it a quarter clockwise
        BufferedImage six = read(ImageProcessor.process(TestImages.withExifOrientation(source, 6)).full());
        assertThat(six.getWidth()).isEqualTo(400);
        assertThat(six.getHeight()).isEqualTo(600);
        assertThat(isRed(six.getRGB(200, 100))).isTrue();
        assertThat(isBlue(six.getRGB(200, 500))).isTrue();

        // 8: a quarter the other way
        BufferedImage eight = read(ImageProcessor.process(TestImages.withExifOrientation(source, 8)).full());
        assertThat(eight.getWidth()).isEqualTo(400);
        assertThat(isBlue(eight.getRGB(200, 100))).isTrue();
        assertThat(isRed(eight.getRGB(200, 500))).isTrue();

        // 3: upside down
        BufferedImage three = read(ImageProcessor.process(TestImages.withExifOrientation(source, 3)).full());
        assertThat(three.getWidth()).isEqualTo(600);
        assertThat(isBlue(three.getRGB(100, 200))).isTrue();
        assertThat(isRed(three.getRGB(500, 200))).isTrue();

        // no note at all: left alone
        BufferedImage plain = read(ImageProcessor.process(source).full());
        assertThat(isRed(plain.getRGB(100, 200))).isTrue();
    }

    @Test
    void metadataIsNotCarriedIntoTheOutput() {
        byte[] withExif = TestImages.withExifOrientation(TestImages.jpeg(800, 600), 6);
        assertThat(new String(withExif, StandardCharsets.ISO_8859_1)).contains("Exif");

        Processed result = ImageProcessor.process(withExif);

        assertThat(new String(result.full(), StandardCharsets.ISO_8859_1)).doesNotContain("Exif");
        assertThat(new String(result.thumb(), StandardCharsets.ISO_8859_1)).doesNotContain("Exif");
    }

    @Test
    void filesThatAreNotJpegOrPngAreRefusedWhateverTheyAreCalled() {
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
            .getBytes(StandardCharsets.UTF_8);
        byte[] gif = "GIF89a\u0001\u0000\u0001\u0000".getBytes(StandardCharsets.ISO_8859_1);

        assertThatThrownBy(() -> ImageProcessor.process(svg)).isInstanceOf(BadImageException.class)
            .hasMessageContaining("JPEG or PNG");
        assertThatThrownBy(() -> ImageProcessor.process(gif)).isInstanceOf(BadImageException.class)
            .hasMessageContaining("JPEG or PNG");
        assertThatThrownBy(() -> ImageProcessor.process(new byte[0])).isInstanceOf(BadImageException.class)
            .hasMessageContaining("empty");
        // looks like a JPEG at the start but is not one
        assertThatThrownBy(() -> ImageProcessor.process(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3, 4, 5}))
            .isInstanceOf(BadImageException.class);
    }

    @Test
    void tinyPicturesAndPicturesClaimingAbsurdSizesAreRefused() {
        assertThatThrownBy(() -> ImageProcessor.process(TestImages.jpeg(100, 100)))
            .isInstanceOf(BadImageException.class)
            .hasMessageContaining("too small");

        // 30,000 x 30,000 pixels would need gigabytes. It must be refused from the header alone.
        assertThatThrownBy(() -> ImageProcessor.process(TestImages.pngClaiming(30_000, 30_000)))
            .isInstanceOf(BadImageException.class)
            .hasMessageMatching(".*(too large|could not be read).*");
    }

    @Test
    void damagedOrodMetadataIsIgnoredNotTrusted() {
        byte[] good = TestImages.withExifOrientation(TestImages.jpeg(400, 300), 6);
        assertThat(ImageProcessor.exifOrientation(good)).isEqualTo(6);

        byte[] cut = java.util.Arrays.copyOf(good, 20);
        assertThat(ImageProcessor.exifOrientation(cut)).isEqualTo(1);
        assertThat(ImageProcessor.exifOrientation(new byte[] {1, 2, 3})).isEqualTo(1);
        assertThat(ImageProcessor.exifOrientation(new byte[0])).isEqualTo(1);

        byte[] nonsense = good.clone();
        nonsense[nonsense.length > 40 ? 30 : 10] = (byte) 0x7F; // corrupt the notes block
        assertThat(ImageProcessor.exifOrientation(nonsense)).isBetween(1, 8);
    }

    private static boolean isJpeg(byte[] d) {
        return d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8;
    }

    private static BufferedImage read(byte[] bytes) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }

    private static int red(int rgb) { return (rgb >> 16) & 0xFF; }
    private static int green(int rgb) { return (rgb >> 8) & 0xFF; }
    private static int blue(int rgb) { return rgb & 0xFF; }
    private static boolean isRed(int rgb) { return red(rgb) > 150 && blue(rgb) < 110; }
    private static boolean isBlue(int rgb) { return blue(rgb) > 150 && red(rgb) < 110; }
}
