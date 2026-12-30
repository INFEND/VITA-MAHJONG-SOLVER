package dev.infend.vitasolver.core;
import java.util.*;
/** Platform-independent pixel analysis shared by Android and JVM regression tests. */
public final class PixelVision {
    private static final int S=18;
    private PixelVision(){}
    private static int red(int p){return (p>>>16)&255;}
    private static int green(int p){return (p>>>8)&255;}
    private static int blue(int p){return p&255;}
    public static final class Detection {
        public final List<Tile> tiles,tray;
        public final float scale;
        public final int visibleCandidates;
        public final boolean trayMode, topOnly;
        public Detection(List<Tile> tiles,float scale,int count,List<Tile> tray,boolean trayMode){this(tiles,scale,count,tray,trayMode,false);}
        public Detection(List<Tile> tiles,float scale,int count,List<Tile> tray,boolean trayMode,boolean topOnly){
            this.tiles=List.copyOf(tiles);this.scale=scale;visibleCandidates=count;
            this.tray=List.copyOf(tray);this.trayMode=trayMode;this.topOnly=topOnly;
        }
    }
    public static Detection detect(int[] px,int w,int h,float factor,String mode,int pass,TemplateLibrary templates){
        if(w<1||h<1||(long)w*h>8_000_000L||px.length!=(long)w*h||!(factor>0))
            throw new IllegalArgumentException("Invalid frame dimensions");
        // The four-slot blue collector is a separate game mode.
        // Its already-selected tiles MUST be included in subsequent matching.
        int[] brown=goldCollector(px,w,h);
        boolean topOnly=!"classic".equals(mode)&&("collector".equals(mode)||brown!=null);
        boolean trayMode=topOnly||"tray".equals(mode)||(!"classic".equals(mode)&&hasTray(px,w,h));
        int delta=pass==1?-20:pass==2?14:0;
        byte[] mask=new byte[w*h];
        for(int y=(int)(h*0.07f);y<(int)(h*0.92f);y++){
            int off=y*w;
            for(int x=0;x<w;x++) {
                int c=px[off+x],r=red(c),g=green(c),b=blue(c);
                int max=Math.max(r,Math.max(g,b)),min=Math.min(r,Math.min(g,b));
                if (r>156+delta && g>153+delta && b>147+delta && max-min<74) mask[off+x]=1;
            }
        }
        int[] queue=new int[w*h];
        List<RectCandidate> candidates=new ArrayList<>();
        List<RectCandidate> fragments=new ArrayList<>();
        int minDim=Math.max(15,w/45),maxDim=Math.max(120,w/4);
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) {
            int idx=y*w+x;
            if(mask[idx]!=1)continue;
            int head=0,tail=1;queue[0]=idx;mask[idx]=2;
            int minX=x,maxX=x,minY=y,maxY=y;
            while(head<tail){
                int t=queue[head++],xx=t%w,yy=t/w;
                if(xx<minX)minX=xx;if(xx>maxX)maxX=xx;
                if(yy<minY)minY=yy;if(yy>maxY)maxY=yy;
                if(xx>0){int n=t-1;if(mask[n]==1){mask[n]=2;queue[tail++]=n;}}
                if(xx+1<w){int n=t+1;if(mask[n]==1){mask[n]=2;queue[tail++]=n;}}
                if(yy>0){int n=t-w;if(mask[n]==1){mask[n]=2;queue[tail++]=n;}}
                if(yy+1<h){int n=t+w;if(mask[n]==1){mask[n]=2;queue[tail++]=n;}}
            }
            int tw=maxX-minX+1,th=maxY-minY+1;
            if(tw>maxDim||th>maxDim*1.5)continue;
            if(tw<minDim||th<minDim||(float)tw/th<0.50||(float)tw/th>1.40){
                if(tw>=6&&th>=6&&tail>=tw*th*0.6f)fragments.add(new RectCandidate(minX,minY,tw,th,tail));
                continue;
            }
            if((float)tail/(tw*th)<0.28f)continue;
            candidates.add(new RectCandidate(minX,minY,tw,th,tail));
        }
        // Estimate board tile dimensions using ONLY the actual playfield.
        // A stored tray tile is smaller and otherwise shifts the median down.
        List<RectCandidate> boardCandidates=new ArrayList<>();
        for(RectCandidate c:candidates)
            if(c.y>h*(trayMode?0.235f:0.13f) && c.y+c.h<h*0.91f)boardCandidates.add(c);
        if(boardCandidates.isEmpty()&&!trayMode)
            return new Detection(Collections.emptyList(),factor,0,Collections.emptyList(),false);

        List<Integer> widths=new ArrayList<>(),heights=new ArrayList<>();
        // Use a coherent size cluster rather than an independent median of every UI fragment.
        RectCandidate anchor=dominantSize(boardCandidates);
        for(RectCandidate c:boardCandidates){
            if(anchor==null||similarSize(anchor,c)){widths.add(c.w);heights.add(c.h);}
        }
        Collections.sort(widths);Collections.sort(heights);
        int medianW=widths.isEmpty()?Math.max(20,w/10):widths.get(widths.size()/2),medianH=heights.isEmpty()?Math.max(24,w/8):heights.get(heights.size()/2);
        List<RectCandidate> selected=new ArrayList<>();
        for(RectCandidate c:boardCandidates){
            if(c.w<medianW*0.70||c.w>medianW*1.35||c.h<medianH*0.70||c.h>medianH*1.35)continue;
            selected.add(c);
        }
        selected.sort(Comparator.comparingInt((RectCandidate c)->c.y).thenComparingInt(c->c.x));
        final TemplateLibrary refs=templates;
        List<Tile> result=new ArrayList<>();
        for(RectCandidate c:selected){
            boolean duplicate=false;
            for(Tile t:result)if(Math.abs(t.centerX()-(c.x+c.w/2))<c.w*0.3 && Math.abs(t.centerY()-(c.y+c.h/2))<c.h*0.3){duplicate=true;break;}
            if(duplicate)continue;
            float[] signature=signature(px,w,h,c);
            if(hasSymbol(signature))result.add(new Tile(result.size(),c.x,c.y,c.w,c.h,signature,new int[0],true,refs.identify(signature)));
            else result.add(new Tile(result.size(),c.x,c.y,c.w,c.h,new float[signature.length],new int[0],false));
        }
        // Keep exposed side strips close to a known face as non-playable blockers.
        // They represent visible geometry, not a reconstructed hidden tile or its symbol.
        if(result.size()>=4){
            List<Tile> full=new ArrayList<>(result);
            for(RectCandidate p:fragments){
                if(p.y<h*(trayMode?0.235f:0.13f)||p.y+p.h>=h*0.91f)continue;
                if(p.w<medianW*0.12f||p.w>medianW*0.48f||p.h<medianH*0.82f||p.h>medianH*1.15f)continue;
                for(Tile t:full){
                    int gap=Math.min(Math.abs(p.x+p.w-t.x),Math.abs(t.x+t.width-p.x));
                    if(gap>Math.max(2,medianW*0.08f)||Math.abs(p.y+p.h/2-t.centerY())>medianH*0.22f)continue;
                    // The strip itself is visible beside a detected tile. Do not tap it.
                    int x=p.x<t.x?p.x+p.w-medianW:p.x;
                    if(x<0||x+medianW>w)continue;
                    boolean occupied=false;
                    for(Tile known:result)if(Math.abs(known.centerX()-(x+medianW/2))<medianW*0.45f&&
                        Math.abs(known.centerY()-(p.y+p.h/2))<medianH*0.45f){occupied=true;break;}
                    if(!occupied)result.add(new Tile(result.size(),x,p.y,medianW,p.h,new float[S*S*4],new int[0],false));
                    break;
                }
            }
        }
        List<Tile> tray=new ArrayList<>();
        if(trayMode) {
            List<RectCandidate> trayCandidates=new ArrayList<>();
            for(RectCandidate c:candidates) {
                if(brown!=null){
                    if(c.x+c.w/2<brown[0]||c.x+c.w/2>brown[2]||c.y+c.h/2<brown[1]||c.y+c.h/2>brown[3])continue;
                }else{
                    if(c.y<h*0.075f || c.y>h*0.23f)continue;
                    if(c.x<w*0.18f || c.x>w*0.82f)continue;
                }
                if(c.w<medianW*0.48f || c.w>medianW*1.12f ||
                   c.h<medianH*0.48f || c.h>medianH*1.12f)continue;
                trayCandidates.add(c);
            }
            trayCandidates.sort(Comparator.comparingInt(c->c.x));
            for(RectCandidate c:trayCandidates){
                float[] sig=signature(px,w,h,c);
                if(hasSymbol(sig))tray.add(new Tile(tray.size(),c.x,c.y,c.w,c.h,sig,new int[0],true,refs.identify(sig)));
                else tray.add(new Tile(tray.size(),c.x,c.y,c.w,c.h,new float[S*S*4],new int[0],false));
            }
        }
        // A filled but unreadable golden slot must not disappear from the occupancy model.
        if(topOnly&&brown!=null){
            int sw=(brown[2]-brown[0])/4,sh=brown[3]-brown[1];
            for(int slot=0;slot<4;slot++){
                int x=brown[0]+slot*sw;
                boolean present=false;
                for(Tile t:tray)if(t.centerX()>=x&&t.centerX()<x+sw){present=true;break;}
                if(present)continue;
                int bright=0,count=0;
                for(int yy=brown[1]+sh/4;yy<brown[3]-sh/4;yy+=3)
                    for(int xx=x+sw/5;xx<x+sw*4/5;xx+=3){
                        int p=px[yy*w+xx];count++;
                        if(red(p)>125&&green(p)>135&&blue(p)>145)bright++;
                    }
                if(count>0&&bright>count*.16f)tray.add(new Tile(tray.size(),x,brown[1],sw,sh,new float[S*S*4],new int[0],false));
            }
        }
        return new Detection(result,factor,boardCandidates.size(),tray,trayMode,topOnly);
    }

    /** Actual 3.23.0 red theme: a gold rectangular frame with four brown slots.
     * Require two long horizontal gold edges and two matching vertical sides.
     * Interior may be occupied, so its brown color alone cannot decide the mode. */
    public static int[] goldCollector(int[] p,int w,int h){
        int left=(int)(w*.265),right=(int)(w*.735);
        int start=(int)(h*.085),end=(int)(h*.205);
        int[] rows=new int[end-start+1];int count=0;
        for(int y=start;y<=end;y++){
            int hits=0;
            for(int k=0;k<15;k++){
                int x=(int)(w*(.30+.40*k/14.0));
                if(gold(p[y*w+x]))hits++;
            }
            if(hits>=13)rows[count++]=y;
        }
        for(int i=0;i<count;i++)for(int j=count-1;j>i;j--){
            int top=rows[i],bottom=rows[j],gap=bottom-top;
            if(gap<h*.045||gap>h*.085)continue;
            int sideHits=0;
            for(int k=1;k<=7;k++){
                int y=top+gap*k/8;
                boolean a=false,b=false;
                for(int dx=-(int)(w*.012);dx<=(int)(w*.012);dx+=Math.max(1,w/500)){
                    a|=gold(p[y*w+left+dx]);b|=gold(p[y*w+right+dx]);
                }
                if(a&&b)sideHits++;
            }
            if(sideHits>=5)return new int[]{(int)(w*.278),top+Math.max(3,w/100),(int)(w*.722),bottom-Math.max(3,w/100)};
        }
        return null;
    }
    private static boolean gold(int c){
        int r=red(c),g=green(c),b=blue(c);
        return r>=125&&g>=65&&g<=160&&r-g>=35&&g-b>=25&&b<95;
    }
    /** The blue tray occupies the screen's upper center; not present in classic Mahjong. */
    private static boolean hasTray(int[] pixels,int width,int height) {
        int matched=0,examined=0;
        for(int y=(int)(height*0.095f);y<(int)(height*0.21f);y+=3) {
            for(int x=(int)(width*0.20f);x<(int)(width*0.80f);x+=3) {
                int c=pixels[y*width+x],r=red(c),g=green(c),b=blue(c);
                examined++;
                if(b>85 && b>r*1.3f && b>g*1.09f)matched++;
            }
        }
        // Auto is heuristic; explicit mode in settings is available if theme colors mislead it.
        return examined>0 && matched>examined*0.045f;
    }

    private static float[] signature(int[] pixels,int width,int height,RectCandidate c) {
        float[] out=new float[S*S*4];
        // Crop away borders/shadow, matching the symbol rather than tile outlines.
        for(int gy=0;gy<S;gy++)for(int gx=0;gx<S;gx++){
            int x=Math.min(width-1,c.x+Math.round(c.w*(0.15f+0.70f*(gx+0.5f)/S)));
            int y=Math.min(height-1,c.y+Math.round(c.h*(0.14f+0.69f*(gy+0.5f)/S)));
            // Area sample instead of one pixel: reduce scaling and antialiasing noise.
            int x2=Math.min(width-1,x+1),y2=Math.min(height-1,y+1);
            int p0=pixels[y*width+x],p1=pixels[y*width+x2],p2=pixels[y2*width+x],p3=pixels[y2*width+x2];
            float r=(red(p0)+red(p1)+red(p2)+red(p3))/1020f;
            float g=(green(p0)+green(p1)+green(p2)+green(p3))/1020f;
            float b=(blue(p0)+blue(p1)+blue(p2)+blue(p3))/1020f;
            float low=Math.min(r,Math.min(g,b));
            float dark=Math.max(0f,(0.77f-low)/0.77f);
            float red=Math.max(0f,r-Math.max(g,b)-0.04f);
            float green=Math.max(0f,g-Math.max(r,b)-0.04f);
            float blue=Math.max(0f,b-Math.max(r,g)-0.04f);
            int i=(gy*S+gx)*4;
            out[i]=Math.min(1,dark);out[i+1]=Math.min(1,red*2f);
            out[i+2]=Math.min(1,green*2f);out[i+3]=Math.min(1,blue*2f);
        }
        return out;
    }

    // Blank tiles are still retained as board blockers, but cannot form a match.
    // Reject near-empty crops and uniform solid blocks as tray entries.
    private static boolean hasSymbol(float[] signature){
        int ink=0;
        for(int i=0;i<signature.length;i+=4)
            if(Math.max(Math.max(signature[i],signature[i+1]),Math.max(signature[i+2],signature[i+3]))>0.12f)ink++;
        return ink>=4&&ink<signature.length/4*0.90f;
    }
    private static boolean similarSize(RectCandidate a,RectCandidate b){
        return b.w>=a.w*0.82f&&b.w<=a.w*1.22f&&b.h>=a.h*0.82f&&b.h<=a.h*1.22f;
    }
    private static RectCandidate dominantSize(List<RectCandidate> candidates){
        RectCandidate best=null;double score=-1;
        for(RectCandidate a:candidates){
            int support=0;
            for(RectCandidate b:candidates)if(similarSize(a,b))support++;
            double value=support*Math.sqrt((double)a.w*a.h);
            if(value>score){score=value;best=a;}
        }
        return best;
    }
    private static final class RectCandidate {
        final int x,y,w,h,area;
        RectCandidate(int x,int y,int w,int h,int area){this.x=x;this.y=y;this.w=w;this.h=h;this.area=area;}
    }
}
