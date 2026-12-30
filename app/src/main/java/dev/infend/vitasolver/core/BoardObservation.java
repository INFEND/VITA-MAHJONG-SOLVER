package dev.infend.vitasolver.core;

import java.util.List;

/** Geometry/face comparison for two successive camera observations.
 * A changed frame is not by itself evidence that the intended move succeeded. */
public final class BoardObservation {
    private BoardObservation(){}
    public static boolean sameFace(Tile a,Tile b){
        if(a.tappable!=b.tappable||a.signature.length!=b.signature.length)return false;
        // Unknown blank faces can be tracked geometrically but not matched for play.
        float inkA=0,inkB=0;
        for(int i=0;i<a.signature.length;i++){inkA+=a.signature[i];inkB+=b.signature[i];}
        if(inkA<0.5f||inkB<0.5f)return inkA<0.5f&&inkB<0.5f;
        return MahjongSolver.distance(a.signature,b.signature)<=0.18f;
    }
    public static Tile at(List<Tile> current,Tile old){
        Tile best=null;
        double min=Double.MAX_VALUE;
        for(Tile t:current){
            if(t.width<old.width*0.75||t.width>old.width*1.30||
               t.height<old.height*0.75||t.height>old.height*1.30)continue;
            double dx=Math.abs(t.centerX()-old.centerX()),dy=Math.abs(t.centerY()-old.centerY());
            if(dx>Math.max(3,old.width*0.15)||dy>Math.max(3,old.height*0.15))continue;
            double score=dx*dx+dy*dy;
            if(score<min){min=score;best=t;}
        }
        return best;
    }
    public static boolean remains(List<Tile> now,Tile old){
        Tile t=at(now,old);
        return t!=null&&sameFace(old,t);
    }
    public static boolean same(List<Tile> a,List<Tile> b){
        if(a.size()!=b.size())return false;
        for(Tile t:a)if(!remains(b,t))return false;
        for(Tile t:b)if(!remains(a,t))return false;
        return true;
    }
    /** ID-based exclusions remain valid only when IDs still point to the same tiles. */
    public static boolean sameIds(List<Tile> a,List<Tile> b){
        if(a.size()!=b.size())return false;
        for(Tile t:a){Tile n=at(b,t);if(n==null||n.id!=t.id||!sameFace(t,n))return false;}
        return true;
    }
    public static boolean pairRemoved(List<Tile> now,Tile first,Tile second){
        return !remains(now,first)&&!remains(now,second);
    }
}
