import java.util.*;
import dev.infend.vitasolver.core.Tile;
import dev.infend.vitasolver.core.MahjongSolver;

/** Can be executed with plain Java 17 even without Android SDK. */
public class SolverSelfTest {
    static Tile tile(int id,int x,int type){
        float[] f=new float[40];f[type]=1;return new Tile(id,x,100,50,64,f);
    }
    public static void main(String[] args){
        List<Tile> line=List.of(tile(0,0,0),tile(1,50,1),tile(2,100,0),tile(3,150,1));
        require(MahjongSolver.isFree(line.get(0),line),"left exposed");
        require(!MahjongSolver.isFree(line.get(1),line),"inside locked");
        require(!MahjongSolver.isFree(line.get(2),line),"inside locked");
        require(MahjongSolver.isFree(line.get(3),line),"right exposed");
        require(MahjongSolver.distance(line.get(0).signature,line.get(2).signature)==0,"exact same");
        require(MahjongSolver.distance(line.get(0).signature,line.get(1).signature)>0.3,"different symbols");
        var move=MahjongSolver.findMove(line,0.2f,MahjongSolver.emptyBanList());
        require(move==null,"No matching pair currently free");
        List<Tile> open=List.of(tile(0,0,0),tile(1,50,1),tile(2,100,0));
        var choice=MahjongSolver.findMove(open,0.2f,MahjongSolver.emptyBanList());
        require(choice!=null && choice.first.id==0 && choice.second.id==2,"Two free equal edge pieces");
        Set<String> banned=MahjongSolver.emptyBanList();banned.add(MahjongSolver.pairKey(choice.first,choice.second));
        require(MahjongSolver.findMove(open,0.2f,banned)==null,"Ban failed candidate");
        Tile held=tile(30,200,0);
        List<Tile> tray=List.of(held);
        var trayChoice=MahjongSolver.findTrayMatch(tray,open,0.2f,MahjongSolver.emptyBanList());
        require(trayChoice!=null && trayChoice.first.id==30,"Choose stored face first");
        require(trayChoice.second.id==0 || trayChoice.second.id==2,"Match stored tile to open board");
        require(MahjongSolver.findTrayMatch(tray,List.of(tile(44,0,1)),0.2f,
            MahjongSolver.emptyBanList())==null,"Reject unmatched stored face");
        // First available pair (0,3) is a trap; other choices can clear both rows.
        int[] faces={0,1,1,0,2,0,2,0};
        List<Tile> trap=new ArrayList<>();
        for(int i=0;i<faces.length;i++){
            float[] f=new float[40];f[faces[i]]=1;
            trap.add(new Tile(i,(i%4)*50,100+(i/4)*120,50,64,f));
        }
        var planned=MahjongSolver.findMove(trap,0.2f,Set.of());
        require(planned!=null&&!MahjongSolver.pairKey(planned.first,planned.second).equals("0:3"),"Avoid known dead end");
        while(!trap.isEmpty()){
            var step=MahjongSolver.findMove(trap,0.2f,Set.of());
            require(step!=null,"Plan clears trap");
            trap.remove(step.first);trap.remove(step.second);
        }
        List<Tile> bridge=List.of(tile(0,0,0),tile(1,50,0),tile(2,100,1));
        var unlock=MahjongSolver.findTrayBridge(List.of(),bridge,0.2f,Set.of());
        require(unlock!=null&&unlock.first.id==0&&unlock.second.id==1,"Tray bridge releases partner");
        require(MahjongSolver.findTrayBridge(List.of(held,held),bridge,0.2f,Set.of())==null,"No risky tray bridge");
        System.out.println("SolverSelfTest: passed greedy-trap and tray safety regressions");
    }
    private static void require(boolean c,String message){if(!c)throw new AssertionError(message);}
}
