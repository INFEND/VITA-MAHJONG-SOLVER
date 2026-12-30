package dev.infend.vitasolver;
import android.graphics.Bitmap;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.*;
import dev.infend.vitasolver.core.Tile;
/** Opt-in local last game frame only; no automatic upload or persistent screenshots. */
public final class DiagnosticSnapshot {
    private static Bitmap frame;
    private static JSONObject report;
    private static String stopReason="";
    private DiagnosticSnapshot(){}
    public static synchronized boolean available(){return frame!=null&&report!=null;}
    public static synchronized void clear(){
        if(frame!=null)frame.recycle();frame=null;report=null;stopReason="";
    }
    public static synchronized void reason(String reason){stopReason=reason;}
    public static synchronized void record(Bitmap bitmap,TileVision.Detection d,int pass,String mode){
        try{
            JSONObject next=new JSONObject();
            next.put("format",1);next.put("timestamp_ms",System.currentTimeMillis());
            next.put("screen_width",bitmap.getWidth());next.put("screen_height",bitmap.getHeight());
            next.put("scale",d.scale);next.put("mode",mode);next.put("tray_mode",d.trayMode);next.put("top_only",d.topOnly);
            next.put("vision_pass",pass);next.put("templates",TileVision.templateCount());
            next.put("visible_candidates",d.visibleCandidates);
            next.put("board",tiles(d.tiles));next.put("tray",tiles(d.tray));
            if(frame!=null)frame.recycle();frame=bitmap;report=next;stopReason="";
        }catch(JSONException e){bitmap.recycle();}
    }
    private static JSONArray tiles(List<Tile> list)throws JSONException{
        JSONArray result=new JSONArray();
        for(Tile t:list){
            JSONObject o=new JSONObject();o.put("id",t.id);o.put("x",t.x);o.put("y",t.y);
            o.put("w",t.width);o.put("h",t.height);o.put("reference",t.reference);o.put("tappable",t.tappable);
            JSONArray signature=new JSONArray();for(float v:t.signature)signature.put((double)v);
            o.put("signature",signature);result.put(o);
        }
        return result;
    }
    public static void export(OutputStream out)throws IOException{
        Bitmap copy;byte[] json;
        synchronized(DiagnosticSnapshot.class){
            if(!available())throw new IOException("Нет диагностического кадра");
            try{
                JSONObject data=new JSONObject(report.toString());data.put("stop_reason",stopReason);
                json=data.toString().getBytes(StandardCharsets.UTF_8);
            }catch(JSONException e){throw new IOException(e);}
            copy=frame.copy(Bitmap.Config.ARGB_8888,false);
        }
        if(copy==null)throw new IOException("Не удалось скопировать кадр");
        try(ZipOutputStream zip=new ZipOutputStream(out)){
            zip.putNextEntry(new ZipEntry("board.json"));zip.write(json);zip.closeEntry();
            zip.putNextEntry(new ZipEntry("screen.png"));
            if(!copy.compress(Bitmap.CompressFormat.PNG,100,zip))throw new IOException("Ошибка PNG");
            zip.closeEntry();
        }finally{copy.recycle();}
    }
}
