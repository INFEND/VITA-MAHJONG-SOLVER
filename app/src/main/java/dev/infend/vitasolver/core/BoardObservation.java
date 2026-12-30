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
        boolean[] used=new boolean[b.size()];
        for(Tile t:a){
            int best=-1;double min=Double.MAX_VALUE;
            for(int i=0;i<b.size();i++){
                Tile n=b.get(i);if(used[i]||!sameFace(t,n))continue;
                if(n.width<t.width*.75f||n.width>t.width*1.30f||n.height<t.height*.75f||n.height>t.height*1.30f)continue;
                double dx=Math.abs(n.centerX()-t.centerX()),dy=Math.abs(n.centerY()-t.centerY());
                if(dx>Math.max(3,t.width*.15f)||dy>Math.max(3,t.height*.15f))continue;
                double score=dx*dx+dy*dy;if(score<min){min=score;best=i;}
            }
            if(best<0)return false;used[best]=true;
        }
        return true;
    }
    /** ID-based exclusions remain valid only when IDs still point to the same tiles. */
    public static boolean sameIds(List<Tile> a,List<Tile> b){
        if(a.size()!=b.size())return false;
        for(Tile t:a){Tile n=at(b,t);if(n==null||n.id!=t.id||!sameFace(t,n))return false;}
        return true;
    }
    /** Verify a single collector tap by multiset, independent of tray slot shifts. */
    public static boolean trayTransition(List<Tile> before,List<Tile> after,Tile tapped,float tolerance){
        if(before.size()>3||after.size()>3)return false;
        java.util.ArrayList<Tile> expected=new java.util.ArrayList<>(before);
        int match=-1;float nearest=Math.min(.24f,tolerance);
        for(int i=0;i<expected.size();i++){
            float d=MahjongSolver.pairDistance(tapped,expected.get(i));
            if(d<=nearest){nearest=d;match=i;}
        }
        if(match>=0)expected.remove(match);else expected.add(tapped);
        if(expected.size()!=after.size())return false;
        return matchMultiset(expected,after,0,0,Math.min(.24f,tolerance));
    }
    private static boolean matchMultiset(List<Tile> expected,List<Tile> after,int index,int used,float limit){
        if(index==expected.size())return true;
        for(int i=0;i<after.size();i++)if((used&(1<<i))==0&&MahjongSolver.pairDistance(expected.get(index),after.get(i))<=limit&&
            matchMultiset(expected,after,index+1,used|(1<<i),limit))return true;
        return false;
    }
    public static boolean pairRemoved(List<Tile> now,Tile first,Tile second){
        return !remains(now,first)&&!remains(now,second);
    }
}
