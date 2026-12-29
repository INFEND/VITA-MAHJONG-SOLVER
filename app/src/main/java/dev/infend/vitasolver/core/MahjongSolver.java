package dev.infend.vitasolver.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Comparator;

/**
 * Bounded graph search over visible tiles. Hidden layers are not assumed known.
 * The vision engine supplies signatures; a move is executed only if the pair is close.
 */
public final class MahjongSolver {
    public static final class Move {
        public final Tile first, second;
        public final float distance;
        public final double score;
        public Move(Tile a, Tile b, float distance, double score) {
            first=a;second=b;this.distance=distance;this.score=score;
        }
    }

    private MahjongSolver() {}

    /** A piece is free when the left or the right side is not physically occupied. */
    public static boolean isFree(Tile tile, List<Tile> tiles) {
        boolean left=false,right=false;
        for (Tile n:tiles) {
            if (tile.id==n.id) continue;
            double ydist=Math.abs(tile.centerY()-n.centerY());
            if (ydist > Math.min(tile.height,n.height)*0.44) continue;
            double diff=n.centerX()-tile.centerX();
            // Only peers in the same row. Heavily overlapping layers remain uncertain.
            double step=(tile.width+n.width)*0.5;
            if (diff < -step*0.64 && diff > -step*1.42) left=true;
            if (diff > step*0.64 && diff < step*1.42) right=true;
        }
        return !(left&&right);
    }

    /** Distance = difference of colored/dark strokes, normalized to ink content. */
    public static float distance(float[] a,float[] b) {
        if(a.length==0||a.length!=b.length) return 1f;
        double diff=0, ink=0;
        for(int i=0;i<a.length;i++) {
            diff+=Math.abs(a[i]-b[i]);
            ink+=Math.max(a[i],b[i]);
        }
        if(ink<0.5) return 1f; // Never match empty/undetected symbols.
        return (float)(diff/(ink+0.001));
    }

    /**
     * Four-slot variant: prefer matching a tile that is already stored.
     * In this mode one board tap is a full move; tapping a second tile blindly
     * can overfill the tray and make the level impossible.
     */
    public static Move findTrayMatch(List<Tile> tray,List<Tile> tiles,
                                     float maxDistance,Set<String> banned) {
        Move best=null;
        for(Tile stored:tray)for(Tile available:tiles) {
            if(!isFree(available,tiles))continue;
            if(banned.contains("T:"+stored.id+":"+available.id))continue;
            float d=distance(stored.signature,available.signature);
            if(d>maxDistance)continue;
            if(best==null || d<best.distance)
                best=new Move(stored,available,d,4.0*(1-d));
        }
        return best;
    }

    // Build the blocker graph and similarity matrix once per frame.
    // Search is bounded, never treats an incomplete camera observation as proof of solvability.
    private static final class Search {
        final List<Tile> tiles;
        final BitSet[] left,right;
        final List<Edge> edges=new ArrayList<>();
        final Map<BitSet,Integer> memo=new HashMap<>();
        final int limit;
        int nodes;
        final long deadline=System.nanoTime()+140_000_000L;
        Search(List<Tile> tiles,float tolerance) {
            this.tiles=tiles;
            int n=tiles.size();
            limit=n<=24?n/2:6;
            left=new BitSet[n];right=new BitSet[n];
            for(int i=0;i<n;i++){
                left[i]=new BitSet(n);right[i]=new BitSet(n);
                Tile a=tiles.get(i);
                for(int j=0;j<n;j++){
                    if(i==j)continue;
                    Tile b=tiles.get(j);
                    double dy=Math.abs(a.centerY()-b.centerY());
                    double dx=b.centerX()-a.centerX(),step=(a.width+b.width)*0.5;
                    if(dy>Math.min(a.height,b.height)*0.44)continue;
                    if(dx < -step*0.64 && dx > -step*1.42)left[i].set(j);
                    if(dx > step*0.64 && dx < step*1.42)right[i].set(j);
                }
                for(int j=0;j<i;j++){
                    float d=distance(a.signature,tiles.get(j).signature);
                    if(d<=tolerance)edges.add(new Edge(j,i,d));
                }
            }
        }
        BitSet all(){BitSet a=new BitSet(tiles.size());a.set(0,tiles.size());return a;}
        boolean free(int i,BitSet live){return live.get(i)&&(!left[i].intersects(live)||!right[i].intersects(live));}
        BitSet after(BitSet live,Edge e){BitSet b=(BitSet)live.clone();b.clear(e.a);b.clear(e.b);return b;}
        double rank(BitSet live,Edge e){
            BitSet next=after(live,e);
            int opens=0;
            for(int i=next.nextSetBit(0);i>=0;i=next.nextSetBit(i+1))
                if(!free(i,live)&&free(i,next))opens++;
            return opens*0.7+(1-e.d)*4.0;
        }
        List<Edge> moves(BitSet live){
            BitSet free=new BitSet(tiles.size());
            for(int i=live.nextSetBit(0);i>=0;i=live.nextSetBit(i+1))if(free(i,live))free.set(i);
            List<Edge> out=new ArrayList<>();
            for(Edge e:edges)if(free.get(e.a)&&free.get(e.b))out.add(e);
            // Cache score before sort rather than repeating graph scans per comparison.
            Map<Edge,Double> ranks=new HashMap<>();
            for(Edge e:out)ranks.put(e,rank(live,e));
            out.sort(Comparator.comparingDouble((Edge e)->ranks.get(e)).reversed());
            return out;
        }
        int depth(BitSet live,int remaining,int cap){
            if(remaining==0||live.isEmpty())return 0;
            if(nodes>=cap||System.nanoTime()>=deadline)return 0;
            Integer saved=memo.get(live);
            if(saved!=null)return Math.min(saved,remaining);
            nodes++;
            int best=0,max=Math.min(remaining,live.cardinality()/2);
            if(max==0)return 0;
            List<Edge> choices=moves(live);
            int width=tiles.size()<=24?choices.size():Math.min(12,choices.size());
            for(int i=0;i<width;i++){
                if(nodes>=cap||System.nanoTime()>=deadline)break;
                best=Math.max(best,1+depth(after(live,choices.get(i)),remaining-1,cap));
                if(best==max)break;
            }
            // Cache only a proven maximum (or exhaustive dead end); never cache a timeout as failure.
            if(best==max||choices.isEmpty())memo.put((BitSet)live.clone(),best);
            return best;
        }
    }
    private static final class Edge {
        final int a,b; final float d;
        Edge(int a,int b,float d){this.a=a;this.b=b;this.d=d;}
    }

    public static Move findMove(List<Tile> tiles,float maxDistance,Set<String> banned) {
        if(tiles.size()<2)return null;
        Search search=new Search(tiles,maxDistance);
        BitSet live=search.all();
        List<Edge> choices=search.moves(live);
        choices.removeIf(e->banned.contains(pairKey(tiles.get(e.a),tiles.get(e.b))));
        if(choices.isEmpty())return null;
        Move best=null;
        int bestDepth=-1;
        for(int i=0;i<choices.size();i++){
            Edge e=choices.get(i);
            if(i>0&&(search.nodes>=6000||System.nanoTime()>=search.deadline))break;
            int cap=Math.min(6000,search.nodes+Math.max(80,6000/Math.min(choices.size(),60)));
            int depth=1+search.depth(search.after(live,e),Math.max(0,search.limit-1),cap);
            double rank=search.rank(live,e);
            if(depth>bestDepth||(depth==bestDepth&&(best==null||rank>best.score))){
                bestDepth=depth;best=new Move(tiles.get(e.a),tiles.get(e.b),e.d,rank);
            }
            if(depth>=search.limit)break;
        }
        return best;
    }

    /** Only make a non-pair tray tap if removing it releases a visible matching face.
     * Leave room for its partner; never guess with a nearly full tray. */
    public static Move findTrayBridge(List<Tile> tray,List<Tile> tiles,float tolerance,Set<String> banned){
        if(tray.size()>1)return null;
        Move best=null;
        for(Tile a:tiles){
            if(!isFree(a,tiles)||banned.contains("B:"+a.id))continue;
            List<Tile> remaining=new ArrayList<>(tiles);
            remaining.remove(a);
            for(Tile b:remaining){
                if(isFree(b,tiles)||!isFree(b,remaining))continue;
                float d=distance(a.signature,b.signature);
                if(d>Math.min(tolerance,0.20f))continue;
                if(best==null||d<best.distance)best=new Move(a,b,d,1-d);
            }
        }
        return best;
    }

    public static String pairKey(Tile a,Tile b) {
        int lo=Math.min(a.id,b.id),hi=Math.max(a.id,b.id);
        return lo+":"+hi;
    }

    public static Set<String> emptyBanList(){return new HashSet<>();}
}
