import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipFile;
import shadow.bundletool.com.android.zipflinger.BytesSource;
import shadow.bundletool.com.android.zipflinger.ZipArchive;
import shadow.bundletool.com.android.zipflinger.ZipSource;

/** AMap 9.1.0.600087, ARMv7 only. The calling script checks the input APK digest. */
public final class SearchBuild {
    private static final String LIB = "lib/armeabi-v7a/";

    private static void replace(ByteBuffer data, int offset, int expected, int replacement) {
        if (data.getInt(offset) != expected)
            throw new IllegalArgumentException("Unexpected resource at " + Integer.toHexString(offset));
        data.putInt(offset, replacement);
    }

    private static byte[] library(ZipFile apk, String name) throws IOException {
        try (var in = apk.getInputStream(apk.getEntry(LIB + name))) {
            return in.readAllBytes();
        }
    }

    private static Map<String, byte[]> layouts(ZipFile apk) throws IOException {
        var changed = new TreeMap<String, byte[]>();
        // Reference widths from the 742 / 1169 compact / expanded width ratio.
        // Take half of the width deficit as the requested increase, about 18%.
        // Map features scale linearly. Give the UI that much more touch area,
        // so each edge grows by about 9%. Retain the original 600-unit height.
        double widthRatio = 742.0 / 1169.0;
        double gain = 1.0 + (1.0 - widthRatio) / 2.0;
        adjustWidth(apk, changed, "libhsl.so", 0x1aad4c, gain);
        adjustWidth(apk, changed, "libGFrame.so", 0x12b404, Math.sqrt(gain));
        return changed;
    }

    private static void adjustWidth(ZipFile apk, Map<String, byte[]> out, String name,
                                    int offset, double gain) throws IOException {
        var data = ByteBuffer.wrap(library(apk, name)).order(ByteOrder.LITTLE_ENDIAN);
        if (data.getInt(offset) != 0x7016f44f) throw new IOException("Unexpected reference height");
        // Round to multiples of 8. This Thumb-2 mov.w encoding only covers
        // reference widths 512..1020 in steps of four.
        int width = 8 * (int) Math.round(1024.0 / gain / 8);
        if (width < 512 || width >= 1024) throw new IOException("Unencodable width " + width);
        int widthInstruction = 0x7100f44f | ((width / 4 - 128) << 16);
        replace(data, offset + 4, 0x6180f44f, widthInstruction);
        System.out.println(name + " reference width " + width);
        out.put(LIB + name, data.array());
    }

    public static void main(String[] args) throws Exception {
        Path source = Path.of(args[0]);
        Map<String, byte[]> changed;
        try (var apk = new ZipFile(source.toFile())) {
            changed = layouts(apk);
        }
        changed.put("classes.dex", java.nio.file.Files.readAllBytes(Path.of(args[2])));
        var input = new ZipSource(source);
        for (String name : input.entries().keySet()) {
            if (!changed.containsKey(name) && !name.matches("META-INF/(ANDROID\\.(RSA|SF)|MANIFEST\\.MF)"))
                input.select(name, name);
        }
        try (var output = new ZipArchive(Path.of(args[1]))) {
            output.add(input);
            for (var entry : changed.entrySet())
                output.add(new BytesSource(entry.getValue(), entry.getKey(), 9));
        }
    }
}
