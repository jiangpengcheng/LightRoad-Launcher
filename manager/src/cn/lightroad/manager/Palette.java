package cn.lightroad.manager;

/** Shared by the monitor controls, custom-drawn rows and performance graphs. */
final class Palette {
    static final Palette DAY=new Palette(true), NIGHT=new Palette(false);
    final int background,panel,control,header,line,ink,muted,accent,selected,filter;
    final int warning,danger,graph,number,lock,arrow;

    private Palette(boolean day){
        background=day?0xffe8eff9:0xff0b1322;
        panel=day?0xfffafcff:0xff151f31;
        control=day?0xffdfeaf8:0xff223147;
        header=day?0xffedf3fc:0xff1b293e;
        line=day?0xffdbe7f6:0xff253248;
        ink=day?0xff132745:0xfff4f8ff;
        muted=day?0xff536886:0xff98abc3;
        accent=day?0xff006f61:0xff50dfc0;
        selected=day?0xff2366d8:0xff397aff;
        filter=day?0xffcaeee6:0xff154b4a;
        warning=day?0xffa34a00:0xffffad68;
        danger=day?0xffb22222:0xffff8078;
        graph=day?0xff175bc6:0xff85b6ff;
        number=day?0xff314c70:0xffc5d4e7;
        lock=day?0xff58718e:0xff8295ae;
        arrow=day?0xff436287:0xffb2c6e1;
    }
}
