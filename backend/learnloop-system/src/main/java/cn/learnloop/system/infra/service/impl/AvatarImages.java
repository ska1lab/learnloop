package cn.learnloop.system.infra.service.impl;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;
import java.util.zip.CRC32;

/** 校验容器与解码结果，仅输出去元数据的静态 PNG。 */
final class AvatarImages {
    private static final int MAX_BYTES = 2 * 1024 * 1024;

    private AvatarImages() {
    }

    static byte[] normalize(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw invalid();
        }
        String name = file.getOriginalFilename();
        if (name == null || name.contains("/") || name.contains("\\") || name.contains("..")
                || name.lastIndexOf('.') < 1) {
            throw invalid();
        }
        String format = switch (name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)) {
            case "jpeg", "jpg" -> "jpeg";
            case "png" -> "png";
            case "webp" -> "webp";
            default -> throw invalid();
        };
        if (!("image/" + format).equalsIgnoreCase(file.getContentType())) {
            throw invalid();
        }
        try {
            byte[] bytes = file.getBytes();
            if (!validContainer(bytes, format)) {
                throw invalid();
            }
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) {
                    throw invalid();
                }
                ImageReader reader = readers.next();
                try {
                    if (!format.equalsIgnoreCase(reader.getFormatName())) {
                        throw invalid();
                    }
                    reader.setInput(input, true, true);
                    reader.addIIOReadWarningListener((source, warning) -> { throw invalid(); });
                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);
                    if (width < 1 || height < 1 || width > 8192 || height > 8192 || (long) width * height > 16_000_000) {
                        throw invalid();
                    }
                    return resize(reader.read(0));
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException | RuntimeException ex) {
            throw invalid();
        }
    }

    private static boolean validContainer(byte[] bytes, String format) {
        int size = bytes.length;
        if (size < 20) {
            return false;
        }
        ByteBuffer data = ByteBuffer.wrap(bytes);
        if ("jpeg".equals(format)) {
            return data.getShort() == (short) 0xffd8 && data.getShort(size - 2) == (short) 0xffd9;
        }
        if ("webp".equals(format)) {
            // RIFF / WEBP，拒绝动画 VP8X。
            return data.getInt(0) == 0x52494646 && data.getInt(8) == 0x57454250
                    && (data.getInt(12) != 0x56503858 || (size > 20 && (bytes[20] & 2) == 0))
                    && data.order(ByteOrder.LITTLE_ENDIAN).getInt(4) == size - 8;
        }
        if (data.getLong() != 0x89504e470d0a1a0aL) {
            return false;
        }
        while (data.remaining() >= 12) {
            int length = data.getInt();
            int type = data.getInt();
            if (length < 0 || length > data.remaining() - 4 || type == 0x6163544c) { // acTL
                return false;
            }
            CRC32 crc = new CRC32();
            crc.update(bytes, data.position() - 4, length + 4);
            data.position(data.position() + length);
            if ((int) crc.getValue() != data.getInt()) {
                return false;
            }
            if (type == 0x49454e44) { // IEND
                return length == 0 && !data.hasRemaining();
            }
        }
        return false;
    }

    private static byte[] resize(BufferedImage image) throws IOException {
        double scale = Math.min(1, 512d / Math.max(image.getWidth(), image.getHeight()));
        int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
        var png = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = png.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        var output = new ByteArrayOutputStream();
        ImageIO.write(png, "png", output);
        return output.toByteArray();
    }

    private static ServiceException invalid() {
        return new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请上传 2 MB 以内的有效 JPG、PNG 或 WebP 静态图片");
    }
}
