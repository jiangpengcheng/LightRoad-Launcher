import cn.lightroad.navprofile.Profile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

/** Run on the host JDK. Only synthetic test files are used. */
public class ProfileTest {
    interface Operation { void run() throws IOException; }
    static void reject(Operation op) throws IOException {
        try { op.run(); } catch (IOException expected) { return; }
        throw new AssertionError("Unsafe change was allowed");
    }
    static void check(boolean result) {
        if (!result) throw new AssertionError();
    }
    static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }
    static void same(Path file, byte[] data) throws IOException {
        check(Arrays.equals(Files.readAllBytes(file), data));
    }
    static String sample(String separator, int value) {
        return String.join(separator, "\ufeff带城市天气播报=" + value, "城市播报省=0",
            "城市播报市 = " + value + "  # 1", "城市播报县或区域=" + value,
            "天气问候语=" + value, "抓日志log=" + value, "设置dpi值=205", "导航红绿灯播报=1",
            String.join(separator, Collections.nCopies(50, "# keep this line")));
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Path.of(args[0]), "profile-test-");
        Path shared = Files.createDirectory(root.resolve("shared"));
        Path storage = root.resolve("private");
        Path settings = shared.resolve("hougeSettings.txt");
        Path xml = shared.resolve("amapauto9/sm_channels.xml");
        Path backup = storage.resolve("nav-profile-v1.bak");
        byte[] channels = bytes("<resources/>");
        Profile model = new Profile(shared.toFile(), storage.toFile(), channels);
        reject(model::applyBasic);
        String src = sample("\n", 1);
        for (byte[] bad : new byte[][] {
                bytes(src + "\n\n"), bytes(src.replace("城市播报省", "城市播报市")),
                bytes(src.replace("抓日志log=1", "抓日志log=2")), new byte[]{(byte)0xff}}) {
            Files.write(settings, bad);
            reject(model::apply);
            reject(model::applyBasic);
            same(settings, bad);
            check(!Files.exists(backup));
        }
        for (String line : new String[]{"\n", "\r", "\r\n"}) {
            byte[] original = bytes(sample(line, 1)), edited = bytes(sample(line, 0));
            Files.write(settings, original);
            check(model.status().equals("ready"));
            model.applyBasic();
            check(model.status().equals("basic") && !Files.exists(xml));
            same(settings, edited);
            Files.write(settings, bytes("other change"));
            check(model.status().equals("changed"));
            reject(model::restore);
            same(settings, bytes("other change"));
            Files.write(settings, edited);
            model.restore();
            same(settings, original);
            model.apply();
            same(settings, edited);
            same(xml, channels);
            Files.delete(xml);
            check(model.status().equals("partial"));
            model.apply();
            check(model.status().equals("applied"));
            same(xml, channels);
            Files.write(xml, bytes("foreign"));
            reject(model::restore);
            same(xml, bytes("foreign"));
            Files.write(xml, channels);
            byte[] saved = Files.readAllBytes(backup);
            byte[] corrupt = saved.clone();
            corrupt[16] ^= 1;
            Files.write(backup, corrupt);
            reject(model::restore);
            same(settings, edited);
            Files.write(backup, saved);
            model.restore();
            same(settings, original);
            check(!Files.exists(xml) && !Files.exists(backup));
        }
        Files.write(xml, channels);
        reject(model::apply);
        reject(model::applyBasic);
        same(xml, channels);
        System.out.println("Profile tests passed");
    }
}
