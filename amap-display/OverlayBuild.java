import com.android.tools.smali.baksmali.Baksmali;
import com.android.tools.smali.baksmali.BaksmaliOptions;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import com.android.tools.smali.smali.Smali;
import com.android.tools.smali.smali.SmaliOptions;
import shadow.bundletool.com.android.zipflinger.BytesSource;
import shadow.bundletool.com.android.zipflinger.ZipArchive;
import shadow.bundletool.com.android.zipflinger.ZipSource;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;

public final class OverlayBuild {
    private static final Opcodes API = Opcodes.forApi(19);
    private static final List<String> TARGETS = List.of("Lfloatapp/FloatWindowsManage;");
    private static final List<String> SEARCH_TARGETS = List.of("Lfloatapp/FloatWindowsManage;", "Lq80;");

    static void extract(Path apk, List<String> targets) throws IOException {
        Files.createDirectories(Path.of("stock"));
        try (var zip = new ZipFile(apk.toFile());
             var in = zip.getInputStream(zip.getEntry("classes.dex"))) {
            Files.copy(in, Path.of("original.dex"), StandardCopyOption.REPLACE_EXISTING);
        }
        var dex = DexFileFactory.loadDexFile(new File("original.dex"), API);
        var options = new BaksmaliOptions();
        options.apiLevel = 19;
        if (!Baksmali.disassembleDexFile(dex, new File("stock"), 2, options, targets))
            throw new IOException("Failed to extract the overlay classes");
        for (String target : targets) {
            Path file = Path.of("stock", target.substring(1, target.length()-1) + ".smali");
            if (!Files.isRegularFile(file)) throw new IOException("Missing " + file);
        }
    }

    static Path smaliFile(String type) {
        return Path.of(type.substring(1, type.length()-1) + ".smali");
    }

    // Assemble only the edited classes. All other class definitions come from the input DEX.
    static void merge(boolean useHelpers, List<String> targets) throws IOException {
        var original = DexFileFactory.loadDexFile(new File("original.dex"), API);
        var changed = new LinkedHashSet<String>();
        var sources = new ArrayList<String>();
        for (String type : targets) {
            Path file = smaliFile(type);
            Path edited = Path.of("work").resolve(file);
            if (Files.mismatch(Path.of("stock").resolve(file), edited) != -1) {
                changed.add(type);
                sources.add(edited.toString());
            }
        }
        if (sources.isEmpty()) throw new IOException("No changes to map display code");
        var options = new SmaliOptions();
        options.apiLevel = 19;
        options.outputDexFile = "edits.dex";
        if (!Smali.assemble(options, sources)) throw new IOException("Cannot assemble map display code");
        var edits = DexFileFactory.loadDexFile(new File(options.outputDexFile), API);
        var pool = new DexPool(API);
        for (ClassDef def : original.getClasses())
            if (!changed.contains(def.getType())) pool.internClass(def);
        for (ClassDef def : edits.getClasses()) {
            if (!changed.remove(def.getType())) throw new IOException("Unexpected edit " + def.getType());
            pool.internClass(def);
        }
        if (!changed.isEmpty()) throw new IOException("Missing replacement " + changed);
        int helpers = 0;
        if (useHelpers) {
            var extra = DexFileFactory.loadDexFile(new File("helpers/classes.dex"), API);
            for (ClassDef def : extra.getClasses()) {
                if (!def.getType().startsWith("Lfloatapp/"))
                    throw new IOException("Unexpected helper " + def.getType());
                pool.internClass(def);
                helpers++;
            }
        }
        var output = new FileDataStore(new File("classes.dex"));
        try {
            pool.writeTo(output);
        } finally {
            output.close();
        }
        var merged = DexFileFactory.loadDexFile(new File("classes.dex"), API);
        if (merged.getClasses().size() != original.getClasses().size() + helpers)
            throw new IOException("Unexpected class count");
        System.out.println("Display edits: " + sources + ", helper classes: " + helpers);
    }

    // Transfer compressed APK entries verbatim. The original signing metadata is not applicable.
    static void pack(Path apk) throws IOException {
        Path output = Path.of("unsigned.apk");
        var input = new ZipSource(apk);
        for (String name : input.entries().keySet()) {
            if (!name.equals("classes.dex") && !name.matches("META-INF/(ANDROID\\.(RSA|SF)|MANIFEST\\.MF)"))
                input.select(name, name);
        }
        Files.deleteIfExists(output);
        try (var archive = new ZipArchive(output)) {
            archive.add(input);
            archive.add(new BytesSource(new byte[] {1}, "assets/lightroad-crop-v1", 0));
            archive.add(new BytesSource(Path.of("classes.dex"), "classes.dex", 6));
        }
    }

    public static void main(String[] args) throws Exception {
        var apk = Path.of(args[1]);
        switch (args[0]) {
            case "extract" -> extract(apk, TARGETS);
            case "extract-search" -> extract(apk, SEARCH_TARGETS);
            case "merge-search" -> merge(true, SEARCH_TARGETS);
            case "build" -> {
                merge(Boolean.parseBoolean(args[2]), TARGETS);
                pack(apk);
            }
            default -> throw new IllegalArgumentException("Expected extract or build");
        }
    }
}
