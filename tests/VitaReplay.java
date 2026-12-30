import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import dev.infend.vitasolver.core.*;

/** Re-run the production pixel detector on a saved game screenshot, without tapping anything. */
public final class VitaReplay {
    public static void main(String[] args)throws Exception{
        if(args.length<1||args.length>2)throw new IllegalArgumentException("Usage: replay.sh screenshot.png|diagnostic.zip [auto|classic|tray]");
        String mode=args.length==2?args[1]:"auto";
        if(!Set.of("auto","classic","tray","collector").contains(mode))throw new IllegalArgumentException("Unsupported mode");
        BufferedImage image;
        Path path=Path.of(args[0]);
        if(path.toString().toLowerCase(Locale.ROOT).endsWith(".zip")){
            try(ZipFile zip=new ZipFile(path.toFile())){
                ZipEntry entry=zip.getEntry("screen.png");
                if(entry==null||entry.getSize()>40_000_000L)throw new IOException("Missing or oversized screen.png");
                try(InputStream in=zip.getInputStream(entry)){image=ImageIO.read(in);}
            }
        }else image=ImageIO.read(path.toFile());
        if(image==null)throw new IOException("Invalid screenshot");
        float scale=Math.min(1f,1000f/image.getWidth());
        int w=Math.max(1,Math.round(image.getWidth()*scale)),h=Math.max(1,Math.round(image.getHeight()*scale));
        if((long)w*h>8_000_000L)throw new IOException("Unsupported aspect ratio");
        BufferedImage scaled=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=scaled.createGraphics();
        try{g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);g.drawImage(image,0,0,w,h,null);}finally{g.dispose();}
        int[] pixels=scaled.getRGB(0,0,w,h,null,0,w);
        TemplateLibrary refs;
        try(InputStream in=Files.newInputStream(Path.of("app/src/main/assets/vita_templates_full.tsv"))){refs=TemplateLibrary.load(in);}
        for(int pass=0;pass<3;pass++){
            long start=System.nanoTime();
            var d=PixelVision.detect(pixels,w,h,scale,mode,pass,refs);
            System.out.printf(Locale.ROOT,"pass=%d mode=%s board=%d tray=%d vision=%.1fms%n",pass,d.topOnly?"collector":d.trayMode?"tray":"classic",d.tiles.size(),d.tray.size(),(System.nanoTime()-start)/1e6);
            for(Tile t:d.tiles)System.out.printf(Locale.ROOT,"  #%d x=%d y=%d w=%d h=%d playable=%s ref=%s%n",t.id,t.x,t.y,t.width,t.height,t.tappable,t.reference);
            if(d.trayMode){
                var move=MahjongSolver.findTrayPlan(d.tray,d.tiles,.28f,Set.of(),d.topOnly);
                System.out.println(move==null?"  no safe modeled tap":"  tap #"+move.target.id+" pairs="+move.cleared+" completeVisible="+move.clearsVisibleBoard);
            }else{
                var move=MahjongSolver.findMove(d.tiles,.28f,Set.of());
                System.out.println(move==null?"  no modeled pair":"  pair #"+move.first.id+" #"+move.second.id+" distance="+move.distance);
            }
        }
    }
}
