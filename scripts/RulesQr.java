import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import javax.imageio.ImageIO;

/** Generate an account-free verification image from the pinned payload, never from the source photo. */
public final class RulesQr {
    public static void main(String[] args) throws Exception {
        byte[] raw = Files.readAllBytes(Path.of("app/src/main/assets/routing-v2.json"));
        String expected = "be61afeabf0c952bd8b1b485fb782207c98cd09bd1d0ac6f999e128fcb9e7c57";
        if (raw.length != 1486 || !HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw)).equals(expected))
            throw new IllegalStateException("内置分流原文已更改");
        String data = new String(raw, StandardCharsets.US_ASCII);
        var hints = Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.L, EncodeHintType.MARGIN, 6);
        BitMatrix matrix = new QRCodeWriter().encode(data, BarcodeFormat.QR_CODE, 0, 0, hints);
        int scale = 10, side = scale * matrix.getWidth();
        BufferedImage frame = new BufferedImage(side, side, BufferedImage.TYPE_BYTE_BINARY);
        for(int y=0;y<side;y++) for(int x=0;x<side;x++)
            frame.setRGB(x,y,matrix.get(x/scale,y/scale) ? 0xFF000000 : 0xFFFFFFFF);
        Path path = Path.of("docs/Darrio-rules.png");
        if(args.length==0) {
            if(!ImageIO.write(frame,"png",path.toFile())) throw new IllegalStateException("无法写入规则图片");
        } else if(!Arrays.equals(args,new String[]{"--check"})) throw new IllegalArgumentException("仅支持 --check");
        var saved = ImageIO.read(path.toFile());
        if(saved.getWidth()!=side || saved.getHeight()!=side) throw new IllegalStateException("大小异常");
        int[] pixels=saved.getRGB(0,0,side,side,null,0,side);
        if(!Arrays.equals(pixels,frame.getRGB(0,0,side,side,null,0,side))) throw new IllegalStateException("图像不匹配");
        var decoded = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(side,side,pixels))));
        var segments=(List<?>)decoded.getResultMetadata().get(ResultMetadataType.BYTE_SEGMENTS);
        if (!data.equals(decoded.getText()) || segments.size()!=1 || !Arrays.equals(raw,(byte[])segments.get(0)))
            throw new IllegalStateException("规则图片解码校验失败");
        System.out.println("分流二维码已核对 "+side+" x "+side+"  "+raw.length+" 字节  "+expected);
    }
}
