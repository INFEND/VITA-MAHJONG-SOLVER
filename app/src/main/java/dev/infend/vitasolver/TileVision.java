package dev.infend.vitasolver;

import android.graphics.Bitmap;
import android.graphics.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import dev.infend.vitasolver.core.Tile;
import dev.infend.vitasolver.core.TemplateLibrary;
import android.content.Context;

/**
 * Visible tile detector with optional sprite-derived reference identities.
 * Does not reliably infer obscured/stacked pieces or every Vita skin.
 */
public final class TileVision {
    private static final int MAX_W=1000;
    private static final int S=18;
    private TileVision(){}
    private static volatile TemplateLibrary templates=TemplateLibrary.empty();
    public static int templateCount(){return templates.size();}
    public static synchronized void initTemplates(Context c){
        java.io.File file=new java.io.File(c.getFilesDir(),"vita_templates.tsv");
        if(file.isFile())try(java.io.InputStream in=new java.io.FileInputStream(file)){templates=TemplateLibrary.load(in);return;}catch(java.io.IOException ignored){}
        try(java.io.InputStream in=c.getAssets().open("vita_templates_full.tsv")){templates=TemplateLibrary.load(in);return;}catch(java.io.IOException ignored){}
        try(java.io.InputStream in=c.getAssets().open("vita_templates.gz.b64")){templates=TemplateLibrary.loadCompressed(in);}catch(java.io.IOException ignored){templates=TemplateLibrary.empty();}
    }
    public static synchronized void resetTemplates(Context c) throws java.io.IOException{
        TemplateLibrary built;
        try(java.io.InputStream in=c.getAssets().open("vita_templates_full.tsv")){built=TemplateLibrary.load(in);}
        java.io.File custom=new java.io.File(c.getFilesDir(),"vita_templates.tsv");
        if(custom.exists()&&!custom.delete())throw new java.io.IOException("Не удалось удалить пользовательскую библиотеку");
        templates=built;
    }
    public static synchronized int importTemplates(Context c,java.io.InputStream in) throws java.io.IOException{
        byte[] data=TemplateLibrary.readLimited(in);TemplateLibrary lib=TemplateLibrary.load(new java.io.ByteArrayInputStream(data));
        android.util.AtomicFile target=new android.util.AtomicFile(new java.io.File(c.getFilesDir(),"vita_templates.tsv"));
        java.io.FileOutputStream os=target.startWrite();
        try{os.write(data);target.finishWrite(os);}catch(java.io.IOException e){target.failWrite(os);throw e;}
        templates=lib;return lib.size();
    }

    public static final class Detection {
        public final List<Tile> tiles;
        public final float scale;
        public final int visibleCandidates;
        public final List<Tile> tray;
        public final boolean trayMode,topOnly;
        Detection(List<Tile> tiles,float scale,int count,List<Tile> tray,boolean trayMode,boolean topOnly){
            this.tiles=tiles;this.scale=scale;visibleCandidates=count;
            this.tray=tray;this.trayMode=trayMode;this.topOnly=topOnly;
        }
    }

    public static Detection detect(Bitmap screenshot){return detect(screenshot,"auto");}
    public static Detection detect(Bitmap screenshot,String mode){return detect(screenshot,mode,0);}
    public static Detection detect(Bitmap screenshot,String mode,int pass) {
        float factor=Math.min(1f,(float)MAX_W/screenshot.getWidth());
        int w=Math.max(1,Math.round(screenshot.getWidth()*factor));
        int h=Math.max(1,Math.round(screenshot.getHeight()*factor));
        Bitmap source=factor==1f?screenshot:Bitmap.createScaledBitmap(screenshot,w,h,true);
        int[] px=new int[w*h];
        source.getPixels(px,0,w,0,0,w,h);
        if(source!=screenshot)source.recycle();
        dev.infend.vitasolver.core.PixelVision.Detection d=dev.infend.vitasolver.core.PixelVision.detect(px,w,h,factor,mode,pass,templates);
        return new Detection(d.tiles,d.scale,d.visibleCandidates,d.tray,d.trayMode,d.topOnly);
    }
}
