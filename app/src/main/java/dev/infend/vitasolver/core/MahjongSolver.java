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
        if(!tile.tappable)return false;
        boolean left=false,right=false;
        for (Tile n:tiles) {
            if (tile.id==n.id) continue;
            if(covers(tile,n.id))return false;
            if(covers(n,tile.id))continue;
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

    private static boolean covers(Tile tile,int id){for(int n:tile.covers)if(n==id)return true;return false;}

    /** Distance = difference of colored/dark strokes, normalized to ink content. */
    public static float distance(float[] a,float[] b) {
        if(a.length==0||a.length!=b.length) return 1f;
        double diff=0, ink=0, inkA=0, inkB=0;
        for(int i=0;i<a.length;i++) {
            diff+=Math.abs(a[i]-b[i]);
            ink+=Math.max(a[i],b[i]);inkA+=a[i];inkB+=b[i];
        }
        if(inkA<0.5||inkB<0.5||ink<0.5) return 1f; // Never match empty/undetected symbols.
        float raw=(float)(diff/(ink+0.001));
        // Only image signatures have this layout. Keep exact synthetic/type signatures unchanged.
        if(a.length!=18*18*4||raw<0.075f||raw>0.65f)return raw;
        float best=raw;
        for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
            if(dx==0&&dy==0)continue;
            if(dx!=0&&dy!=0)continue;
            float aligned=shiftDistance(a,b,dx,dy)+0.045f;
            if(aligned<best)best=aligned;
        }
        return best;
    }

    /** Strongly different labels can veto a dubious match, but a label never authorizes one. */
    public static float pairDistance(Tile a,Tile b){
        float d=distance(a.signature,b.signature);
        if(d>=.14f&&!a.reference.isEmpty()&&!b.reference.isEmpty()&&!a.reference.equals(b.reference))return 1f;
        return d;
    }
    private static float shiftDistance(float[] a,float[] b,int dx,int dy){
        final int size=18;double diff=0,ink=0;
        for(int y=-1;y<=size;y++)for(int x=-1;x<=size;x++){
            int xx=x+dx,yy=y+dy;
            boolean inA=x>=0&&x<size&&y>=0&&y<size;
            boolean inB=xx>=0&&xx<size&&yy>=0&&yy<size;
            if(!inA&&!inB)continue;
            for(int c=0;c<4;c++){
                float va=inA?a[(y*size+x)*4+c]:0f;
                float vb=inB?b[(yy*size+xx)*4+c]:0f;
                diff+=Math.abs(va-vb);ink+=Math.max(va,vb);
            }
        }
        return ink<0.5?1f:(float)(diff/(ink+0.001));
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
            float d=pairDistance(stored,available);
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
        final BitSet[] left,right,above;
        final float[][] distances;
        final List<Edge> edges=new ArrayList<>();
        final Map<BitSet,Integer> memo=new HashMap<>();
        final int limit;
        int nodes;
        final long deadline=System.nanoTime()+140_000_000L;
        Search(List<Tile> tiles,float tolerance){this(tiles,tolerance,true);}
        Search(List<Tile> tiles,float tolerance,boolean pairEdges){this(tiles,tolerance,pairEdges,false);}
        Search(List<Tile> tiles,float tolerance,boolean pairEdges,boolean topOnly) {
            this.tiles=tiles;
            int n=tiles.size();
            limit=n<=24?n/2:6;
            left=new BitSet[n];right=new BitSet[n];above=new BitSet[n];
            distances=new float[n][n];
            for(int i=0;i<n;i++){
                left[i]=new BitSet(n);right[i]=new BitSet(n);above[i]=new BitSet(n);
                Tile a=tiles.get(i);
                for(int j=0;j<n;j++){
                    if(i==j)continue;
                    Tile b=tiles.get(j);
                    if(covers(a,b.id)){above[i].set(j);continue;}
                    if(covers(b,a.id)||topOnly)continue;
                    double dy=Math.abs(a.centerY()-b.centerY());
                    double dx=b.centerX()-a.centerX(),step=(a.width+b.width)*0.5;
                    if(dy>Math.min(a.height,b.height)*0.44)continue;
                    if(dx < -step*0.64 && dx > -step*1.42)left[i].set(j);
                    if(dx > step*0.64 && dx < step*1.42)right[i].set(j);
                }
                for(int j=0;j<i;j++){
                    Tile other=tiles.get(j);
                    float d=a.tappable&&other.tappable?pairDistance(a,other):1f;
                    distances[i][j]=distances[j][i]=d;
                    if(pairEdges&&d<=tolerance)edges.add(new Edge(j,i,d));
                }
            }
        }
        BitSet all(){BitSet a=new BitSet(tiles.size());a.set(0,tiles.size());return a;}
        boolean free(int i,BitSet live){return live.get(i)&&tiles.get(i).tappable&&!above[i].intersects(live)&&(!left[i].intersects(live)||!right[i].intersects(live));}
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

    public enum SolveStatus { SOLVED, UNSOLVABLE, INCOMPLETE }
    public static final class Solution {
        public final SolveStatus status;
        public final List<Move> moves;
        public final int visited;
        Solution(SolveStatus status,List<Move> moves,int visited){
            this.status=status;this.moves=java.util.Collections.unmodifiableList(new ArrayList<>(moves));this.visited=visited;
        }
    }
    private static final class Exact {
        final Search search;
        final Set<BitSet> dead=new HashSet<>();
        final List<Move> route=new ArrayList<>();
        final int budget;
        final long deadline;
        int nodes;
        boolean exhausted;
        Exact(Search search,int budget,long millis){
            this.search=search;this.budget=budget;deadline=System.nanoTime()+millis*1_000_000L;
        }
        boolean visit(BitSet live){
            if(live.isEmpty())return true;
            if(dead.contains(live))return false;
            if(nodes>=budget||System.nanoTime()>=deadline){exhausted=true;return false;}
            nodes++;
            for(Edge e:search.moves(live)){
                Tile a=search.tiles.get(e.a),b=search.tiles.get(e.b);
                route.add(new Move(a,b,e.d,search.rank(live,e)));
                if(visit(search.after(live,e)))return true;
                route.remove(route.size()-1);
                if(exhausted)return false;
            }
            dead.add((BitSet)live.clone());
            return false;
        }
    }
    /** Solve the supplied complete mathematical board, NOT an unseen game board.
     * Unknown/partial components must not be presented as a complete puzzle. */
    public static Solution solveComplete(List<Tile> tiles,float tolerance,int nodeBudget,long millis){
        Set<Integer> ids=new HashSet<>();
        for(Tile t:tiles)if(!ids.add(t.id)||!t.tappable||distance(t.signature,t.signature)>tolerance)
            return new Solution(SolveStatus.INCOMPLETE,List.of(),0);
        for(Tile t:tiles)for(int id:t.covers)if(id==t.id||!ids.contains(id))
            return new Solution(SolveStatus.INCOMPLETE,List.of(),0);
        if(tiles.size()%2!=0)return new Solution(SolveStatus.UNSOLVABLE,List.of(),0);
        if(tiles.size()>200||nodeBudget<1||millis<1)return new Solution(SolveStatus.INCOMPLETE,List.of(),0);
        Search search=new Search(tiles,tolerance);
        Exact exact=new Exact(search,nodeBudget,Math.min(millis,10000));
        boolean solved=exact.visit(search.all());
        return new Solution(solved?SolveStatus.SOLVED:exact.exhausted?SolveStatus.INCOMPLETE:SolveStatus.UNSOLVABLE,
            solved?exact.route:List.of(),exact.nodes);
    }
    public static Move findMove(List<Tile> tiles,float maxDistance,Set<String> banned) {
        if(tiles.size()<2)return null;
        Search search=new Search(tiles,maxDistance);
        BitSet live=search.all();
        List<Edge> choices=search.moves(live);
        choices.removeIf(e->banned.contains(pairKey(tiles.get(e.a),tiles.get(e.b))));
        if(choices.isEmpty())return null;
        // For a coherent small observation, first try to prove a complete route.
        // It is only a route for the visible model, never a claim about hidden tiles.
        if(tiles.size()<=36&&tiles.size()%2==0&&tiles.stream().allMatch(t->t.tappable&&distance(t.signature,t.signature)<=maxDistance)){
            Exact exact=new Exact(search,2500,65);
            for(Edge e:choices){
                Tile a=tiles.get(e.a),b=tiles.get(e.b);
                if(exact.visit(search.after(live,e)))return new Move(a,b,e.d,search.rank(live,e));
                if(exact.exhausted)break;
            }
        }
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
                float d=pairDistance(a,b);
                if(d>Math.min(tolerance,0.20f))continue;
                if(best==null||d<best.distance)best=new Move(a,b,d,1-d);
            }
        }
        return best;
    }

    /** A planned single tap in the four-slot pair collector.
     * Unmatched first taps are allowed only when the visible simulation proves
     * at least one pair can be cleared without filling the collector. */
    public static final class TrayPlan {
        public final Tile target;
        public final int cleared, taps;
        public final float distance;
        public final boolean clearsVisibleBoard;
        TrayPlan(Tile t,int cleared,int taps,float distance){this(t,cleared,taps,distance,false);}
        TrayPlan(Tile t,int cleared,int taps,float distance,boolean complete){
            target=t;this.cleared=cleared;this.taps=taps;this.distance=distance;clearsVisibleBoard=complete;
        }
    }
    private static final class TraySearch {
        final Search graph;
        final List<Tile> board;
        final List<Tile> all;
        final float[][] d;
        final int initial;
        final int maxDepth;
        final long deadline=System.nanoTime()+180_000_000L;
        final Set<String> visited=new HashSet<>();
        final int budget;
        int nodes=0;
        TrayPlan best;
        TraySearch(List<Tile> tray,List<Tile> board,float tolerance,boolean topOnly){
            this.board=board;all=new ArrayList<>(board);all.addAll(tray);
            initial=tray.size();
            boolean completeCandidate=board.size()<=24&&(board.size()+tray.size())%2==0&&
                all.stream().allMatch(t->t.tappable&&distance(t.signature,t.signature)<=tolerance);
            maxDepth=completeCandidate?board.size():Math.min(board.size(),8);
            budget=completeCandidate?12000:3500;
            graph=new Search(board,tolerance,false,topOnly);
            d=new float[all.size()][all.size()];
            for(int i=0;i<all.size();i++)for(int j=0;j<i;j++)
                d[i][j]=d[j][i]=i<board.size()?graph.distances[i][j]:pairDistance(all.get(i),all.get(j));
        }
        void visit(BitSet live,List<Integer> held,int first,int taps,int cleared,float worst,float tolerance,Set<String> banned){
            if(nodes++>=budget||System.nanoTime()>=deadline||(best!=null&&best.clearsVisibleBoard))return;
            if(first>=0&&cleared>0&&held.size()<=initial){
                boolean complete=live.isEmpty()&&held.isEmpty();
                TrayPlan plan=new TrayPlan(board.get(first),cleared,taps,worst,complete);
                if(complete||best==null||plan.cleared>best.cleared||
                    (plan.cleared==best.cleared&&(plan.taps<best.taps||
                    (plan.taps==best.taps&&plan.distance<best.distance))))best=plan;
            }
            if(taps>=maxDepth||live.isEmpty()||held.size()>=4)return;
            if(best!=null&&cleared+(held.size()+Math.min(live.cardinality(),maxDepth-taps))/2<best.cleared)return;
            String key=first+":"+live+":"+held;
            if(!visited.add(key))return;
            List<int[]> options=new ArrayList<>();
            for(int i=live.nextSetBit(0);i>=0;i=live.nextSetBit(i+1)){
                if(!graph.free(i,live))continue;
                if(first<0&&banned.contains("C:"+board.get(i).id))continue;
                int match=-1;
                float nearest=tolerance;
                for(int k=0;k<held.size();k++){
                    float v=d[i][held.get(k)];
                    if(v<=nearest){nearest=v;match=k;}
                }
                if(match<0&&held.size()>=3)continue;
                // Prefer direct matches and tiles with another recognizable face
                // anywhere in the known board. No blind fill for unique faces.
                boolean partner=match>=0;
                if(!partner){
                    for(int j=live.nextSetBit(0);j>=0;j=live.nextSetBit(j+1))
                        if(j!=i&&d[i][j]<=tolerance){partner=true;break;}
                }
                if(!partner)continue;
                int priority=match>=0?100:0;
                if(match>=0)priority+=(int)((1-nearest)*20);
                else for(int j=live.nextSetBit(0);j>=0;j=live.nextSetBit(j+1))
                    if(j!=i&&graph.free(j,live)&&d[i][j]<=tolerance){priority+=30;break;}
                options.add(new int[]{i,match,priority});
            }
            options.sort((a,b)->Integer.compare(b[2],a[2]));
            int width=live.cardinality()<=18?options.size():Math.min(16,options.size());
            for(int k=0;k<width;k++){
                if(nodes>=budget||System.nanoTime()>=deadline||(best!=null&&best.clearsVisibleBoard))break;
                int[] op=options.get(k);int i=op[0],m=op[1];
                List<Integer> nextHeld=new ArrayList<>(held);
                float nextWorst=worst;
                if(m>=0){nextWorst=Math.max(worst,d[i][held.get(m)]);nextHeld.remove(m);}
                else nextHeld.add(i);
                BitSet next=(BitSet)live.clone();next.clear(i);
                visit(next,nextHeld,first<0?i:first,taps+1,cleared+(m>=0?1:0),nextWorst,tolerance,banned);
            }
        }
    }
    public static TrayPlan findTrayPlan(List<Tile> tray,List<Tile> board,float tolerance,Set<String> banned){return findTrayPlan(tray,board,tolerance,banned,false);}
    public static TrayPlan findTrayPlan(List<Tile> tray,List<Tile> board,float tolerance,Set<String> banned,boolean topOnly){
        if(board.isEmpty()||tray.size()>=4)return null;
        // An unreadable occupied slot cannot safely be treated as a known symbol.
        if(tray.stream().anyMatch(t->!t.tappable||distance(t.signature,t.signature)>.24f))return null;
        float limit=Math.min(tolerance,0.24f);
        // On the observed golden collector, fully exposed faces can be tested
        // independently of same-row neighbors. A verified direct match is preferred.
        if(topOnly){
            TrayPlan direct=null;
            for(Tile t:board){
                if(!isCollectorFree(t,board)||banned.contains("C:"+t.id))continue;
                for(Tile held:tray){
                    float d=pairDistance(t,held);
                    if(d<=limit&&(direct==null||d<direct.distance))direct=new TrayPlan(t,1,1,d);
                }
            }
            if(direct!=null)return direct;
            if(tray.size()<=2){
                for(Tile t:board){
                    if(!isCollectorFree(t,board)||banned.contains("C:"+t.id))continue;
                    for(Tile other:board){
                        if(t.id==other.id||!isCollectorFree(other,board))continue;
                        float d=pairDistance(t,other);
                        if(d<=Math.min(limit,.20f)&&(direct==null||d<direct.distance))direct=new TrayPlan(t,1,2,d);
                    }
                }
                if(direct!=null)return direct;
            }
        }
        TraySearch s=new TraySearch(tray,board,limit,topOnly);
        List<Integer> held=new ArrayList<>();
        for(int i=0;i<tray.size();i++)held.add(board.size()+i);
        s.visit(s.graph.all(),held,-1,0,0,0,limit,banned);
        // A direct existing-tray match is safe even if the bounded search timed out.
        if(s.best==null){
            for(Tile t:board){
                if(!(topOnly?isCollectorFree(t,board):isFree(t,board))||banned.contains("C:"+t.id))continue;
                for(Tile stored:tray){
                    float dist=pairDistance(t,stored);
                    if(dist<=limit&&(s.best==null||dist<s.best.distance))
                        s.best=new TrayPlan(t,1,1,dist);
                }
            }
        }
        // If matrix preparation or search used the deadline, still permit a verified
        // immediate pair, but only when a second slot remains available.
        if(s.best==null&&tray.size()<=2&&!topOnly){
            Move pair=findMove(board,Math.min(limit,.20f),Set.of());
            if(pair!=null&&!banned.contains("C:"+pair.first.id))
                s.best=new TrayPlan(pair.first,1,2,pair.distance);
            else if(pair!=null&&!banned.contains("C:"+pair.second.id))
                s.best=new TrayPlan(pair.second,1,2,pair.distance);
        }
        return s.best;
    }

    public static boolean isCollectorFree(Tile t,List<Tile> board){
        if(!t.tappable)return false;
        for(Tile n:board)if(n.id!=t.id&&covers(t,n.id))return false;
        return true;
    }
    public static String pairKey(Tile a,Tile b) {
        int lo=Math.min(a.id,b.id),hi=Math.max(a.id,b.id);
        return lo+":"+hi;
    }

    public static Set<String> emptyBanList(){return new HashSet<>();}
}
