import com.android.tools.smali.baksmali.Baksmali;
import com.android.tools.smali.baksmali.BaksmaliOptions;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.smali.Smali;
import com.android.tools.smali.smali.SmaliOptions;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Arrays;
import java.util.regex.*;
import java.util.zip.*;

/** One input version only. Rebuild the user's QQ variant as a separate side-by-side app. */
public class BuildBridge {
    static final String OLD="io/github/yuntumusic/qq", NEW="io/github/yuntumusic/lr";
    static final Path source=Path.of("smali");
    static void check(boolean ok,String msg) throws IOException { if(!ok)throw new IOException(msg); }
    static void decode(Path dex)throws IOException{
        var opt=new BaksmaliOptions();
        opt.apiLevel=19;
        check(Baksmali.disassembleDexFile(DexFileFactory.loadDexFile(dex.toFile(),Opcodes.forApi(19)),
                source.toFile(),2,opt),"Could not disassemble");
    }

    static String call(String src,String method,String invoke)throws IOException {
        var m=Pattern.compile("(?m)^\\.method (?:private )?"+Pattern.quote(method)+"\\s*\\n\\s*\\.(?:registers|locals) \\d+\\s*\\n").matcher(src);
        check(m.find(),"Method not found: "+method);
        return src.substring(0,m.end())+"\n    "+invoke+"\n"+src.substring(m.end());
    }

    static void patch() throws Exception {
        decode(Path.of("classes.dex"));
        Path floating=source.resolve(OLD+"/FloatingPlayer.smali");
        String code=Files.readString(floating);
        check(code.contains("private loadLyrics(L"+OLD+"/Track;)V") &&
              code.contains("lyricLines:Lorg/json/JSONArray;"),"Unsupported lyric loader");
        String cls="L"+OLD+"/LyricBridge;->";
        code=call(code,"update(ZZ)V","invoke-static/range {p0 .. p2}, "+cls+"update(L"+OLD+"/FloatingPlayer;ZZ)V");
        code=call(code,"renderLyric()V","invoke-static/range {p0 .. p0}, "+cls+"loaded(L"+OLD+"/FloatingPlayer;)V");
        code=call(code,"destroy()V","invoke-static/range {p0 .. p0}, "+cls+"destroy(L"+OLD+"/FloatingPlayer;)V");
        code+="""

.method final lrService()Lio/github/yuntumusic/qq/PlaybackService;
    .locals 1
    iget-object v0, p0, Lio/github/yuntumusic/qq/FloatingPlayer;->service:Lio/github/yuntumusic/qq/PlaybackService;
    return-object v0
.end method

.method final lrRead(Lio/github/yuntumusic/qq/Track;)Lorg/json/JSONArray;
    .locals 1
    invoke-direct {p0, p1}, Lio/github/yuntumusic/qq/FloatingPlayer;->loadLyrics(Lio/github/yuntumusic/qq/Track;)V
    iget-object v0, p0, Lio/github/yuntumusic/qq/FloatingPlayer;->lyricLines:Lorg/json/JSONArray;
    return-object v0
.end method
""";
        Files.writeString(floating,code);
        try(var files=Files.walk(source)){
            for(Path p:files.filter(f->f.toString().endsWith(".smali")).toList()){
                String s=Files.readString(p);
                Files.writeString(p,s.replace(OLD,NEW)
                    .replace(OLD.replace('/','.'),NEW.replace('/','.'))
                    .replace("云途音乐·QQ","云途音乐·QQ（轻途）"));
            }
        }
        decode(Path.of("bridge/classes.dex"));
        var opts=new SmaliOptions();
        opts.apiLevel=19;opts.jobs=2;opts.outputDexFile="merged.dex";
        check(Smali.assemble(opts,source.toString()),"Could not assemble");
        var merged=DexFileFactory.loadDexFile(new File("merged.dex"),Opcodes.forApi(19));
        var input=DexFileFactory.loadDexFile(new File("classes.dex"),Opcodes.forApi(19));
        check(merged.getClasses().size()==input.getClasses().size()+1,"Unexpected class count");
        for(var c:merged.getClasses())check(!c.getType().contains(OLD),"Unrenamed class");
    }

    static void change(byte[] data,String prev,String value)throws IOException{
        byte[] a=prev.getBytes(StandardCharsets.UTF_16LE), b=value.getBytes(StandardCharsets.UTF_16LE);
        check(a.length==b.length,"String pool size");
        int count=0;
        for(int i=0;i+a.length<=data.length;i+=2){
            if(Arrays.equals(data,i,i+a.length,a,0,a.length)){
                System.arraycopy(b,0,data,i,b.length);count++;
            }
        }
        check(count==1,"Unexpected occurrence count of "+prev+" = "+count);
    }

    static void write(ZipOutputStream out,String name,byte[] data,boolean stored) throws IOException {
        var e=new ZipEntry(name);
        if(stored){
            var crc=new CRC32();crc.update(data);
            e.setMethod(ZipEntry.STORED);e.setSize(data.length);e.setCrc(crc.getValue());
        }
        out.putNextEntry(e);out.write(data);out.closeEntry();
    }

    public static void main(String[] args)throws Exception {
        try(var z=new ZipFile(args[0])){
            Files.copy(z.getInputStream(z.getEntry("classes.dex")),Path.of("classes.dex"));
            patch();
            try(var out=new ZipOutputStream(Files.newOutputStream(Path.of("unsigned.apk")))){
                for(var it=z.entries();it.hasMoreElements();){
                    ZipEntry entry=it.nextElement();
                    String name=entry.getName();
                    if(name.startsWith("META-INF/"))continue;
                    byte[] bytes=z.getInputStream(entry).readAllBytes();
                    if("classes.dex".equals(name))bytes=Files.readAllBytes(Path.of("merged.dex"));
                    if("AndroidManifest.xml".equals(name)||"resources.arsc".equals(name))
                        change(bytes,"io.github.yuntumusic.qq","io.github.yuntumusic.lr");
                    if("AndroidManifest.xml".equals(name)){
                        change(bytes,"云途音乐·QQ","云途QQ·轻途");
                        change(bytes,"0.1.0-rc.4","0.1.0-lr.1");
                    }
                    write(out,name,bytes,entry.getMethod()==ZipEntry.STORED);
                }
            }
        }
    }
}
