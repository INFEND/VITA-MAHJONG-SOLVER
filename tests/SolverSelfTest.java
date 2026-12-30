import java.util.*;
import dev.infend.vitasolver.core.Tile;
import dev.infend.vitasolver.core.MahjongSolver;
import dev.infend.vitasolver.core.BoardObservation;
import dev.infend.vitasolver.core.TemplateLibrary;

/** Can be executed with plain Java 17 even without Android SDK. */
public class SolverSelfTest {
    static Tile tile(int id,int x,int type){
        float[] f=new float[40];f[type]=1;return new Tile(id,x,100,50,64,f);
    }
    public static void main(String[] args) throws Exception{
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
        // The collector can resolve a line whose exposed end tiles differ.
        var collector=MahjongSolver.findTrayPlan(List.of(),line,0.2f,Set.of());
        require(collector!=null&&collector.cleared>=1,"Collector searches beyond immediate pairs");
        require(MahjongSolver.findTrayPlan(List.of(),line,0.2f,Set.of("C:0","C:3"))==null,
            "Failed first taps are excluded");
        List<Tile> almostFull=List.of(tile(100,0,2),tile(101,0,3),tile(102,0,4));
        require(MahjongSolver.findTrayPlan(almostFull,line,0.2f,Set.of())==null,"No unmatched fourth tile");
        var rescue=MahjongSolver.findTrayPlan(List.of(tile(100,0,0),tile(101,0,3),tile(102,0,4)),line,0.2f,Set.of());
        require(rescue!=null&&rescue.target.id==0,"Existing match can rescue a nearly full tray");
        require(MahjongSolver.findTrayPlan(List.of(),List.of(tile(0,0,0)),0.2f,Set.of())==null,"No blind single");
        Tile old=tile(0,0,1);
        Tile jitter=new Tile(0,3,102,50,64,old.signature);
        require(BoardObservation.same(List.of(old),List.of(jitter)),"Small camera jitter is not a new board");
        require(!BoardObservation.same(List.of(old),List.of(tile(0,0,2))),"Changed face detected");
        require(!BoardObservation.sameIds(List.of(old),List.of(tile(8,0,1))),"Changed IDs invalidate bans");
        require(!BoardObservation.pairRemoved(List.of(jitter),old,tile(1,100,1)),"One remaining tile is not a completed pair");
        require(BoardObservation.pairRemoved(List.of(tile(0,0,2)),old,tile(1,100,1)),"New face and missing partner signal pair removal");
        float[] glyph=new float[18*18*4], shifted=new float[glyph.length], other=new float[glyph.length];
        for(int y=5;y<12;y++){glyph[(y*18+7)*4]=1;shifted[(y*18+8)*4]=1;other[(y*18+7)*4+2]=1;}
        // A second fixed stroke provides overlap for the preliminary distance guard.
        for(int x=6;x<14;x++){glyph[(9*18+x)*4]=1;shifted[(9*18+x+1)*4]=1;other[(9*18+x)*4+2]=1;}
        // Broad shifted shape overlaps enough for the alignment search.
        for(int y=4;y<8;y++)for(int x=4;x<10;x++){
            glyph[(y*18+x)*4]=1;shifted[(y*18+x+1)*4]=1;other[(y*18+x)*4+2]=1;
        }
        require(MahjongSolver.distance(glyph,shifted)<0.20f,"One-pixel glyph translation is tolerated");
        require(MahjongSolver.distance(glyph,other)>0.5f,"Distinct color channels must not match");
        require(MahjongSolver.distance(new float[glyph.length],new float[glyph.length])==1f,"Blank glyphs rejected");
        // Explicitly modeled upper faces must be removed before lower faces.
        Tile top1=tile(10,0,0),top2=tile(11,200,0);
        Tile low1=new Tile(12,0,100,50,64,tile(12,0,1).signature,new int[]{10},true);
        Tile low2=new Tile(13,200,100,50,64,tile(13,200,1).signature,new int[]{11},true);
        List<Tile> stacked=List.of(low1,low2,top1,top2);
        require(!MahjongSolver.isFree(low1,stacked),"Upper layer blocks lower");
        require(MahjongSolver.isFree(low1,List.of(low1,low2,top2)),"Removing upper layer releases lower");
        var stackedPlan=MahjongSolver.solveComplete(stacked,0.2f,1000,1000);
        require(stackedPlan.status==MahjongSolver.SolveStatus.SOLVED&&stackedPlan.moves.size()==2,"Solve explicitly modeled stack");
        require(MahjongSolver.pairKey(stackedPlan.moves.get(0).first,stackedPlan.moves.get(0).second).equals("10:11"),"Top pair first");
        require(MahjongSolver.solveComplete(line,0.2f,1000,1000).status==MahjongSolver.SolveStatus.UNSOLVABLE,"Known dead end distinct from timeout");
        require(MahjongSolver.solveComplete(stacked,0.2f,1,1000).status==MahjongSolver.SolveStatus.INCOMPLETE,"Budget exhaustion not unsolvable");
        Tile partial=new Tile(14,50,100,50,64,new float[40],new int[0],false);
        require(!MahjongSolver.isFree(partial,List.of(partial)),"Partial face cannot be tapped");
        require(MahjongSolver.solveComplete(List.of(partial,top1),0.2f,1000,1000).status==MahjongSolver.SolveStatus.INCOMPLETE,"Unknown face cannot prove full solution");
        try(var in=new java.io.FileInputStream("app/src/main/assets/vita_templates.gz.b64")){
            require(TemplateLibrary.loadCompressed(in).size()==42,"All built-in descriptors load");
        }
        byte[] full=java.nio.file.Files.readAllBytes(java.nio.file.Path.of("app/src/main/assets/vita_templates_full.tsv"));
        require(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(full)).equals("f5dac93469a0eb98c08f27ec51940731522d8173a1e104b86a9b148ef11edd05"),"Full original descriptor pack checksum");
        require(TemplateLibrary.load(new java.io.ByteArrayInputStream(full)).size()==722,"Full library bundled");
        Random random=new Random(12345);
        for(int trial=0;trial<200;trial++){
            byte[] a=new byte[64],b=new byte[64];random.nextBytes(a);random.nextBytes(b);
            int diff=0,ink=0;
            for(int k=0;k<64;k++)for(int j=0;j<4;j++){
                int av=((a[k]&255)>>(j*2))&3,bv=((b[k]&255)>>(j*2))&3;
                diff+=Math.abs(av-bv);ink+=Math.max(av,bv);
            }
            require(Math.abs(TemplateLibrary.packedDistance(a,b)-(ink<4?1f:(float)diff/ink))<0.000001f,"Packed LUT preserves exact metric");
        }
        // Solvable random nested rows: symmetric matching allows the outer pairs to be removed.
        for(int trial=0;trial<60;trial++){
            int pairs=3+random.nextInt(6);
            List<Tile> row=new ArrayList<>();
            int[] kinds=new int[pairs];for(int k=0;k<pairs;k++)kinds[k]=random.nextInt(8);
            for(int k=0;k<pairs*2;k++)row.add(tile(k,k*50,kinds[Math.min(k,pairs*2-1-k)]));
            while(!row.isEmpty()){
                var step=MahjongSolver.findMove(row,.20f,Set.of());
                require(step!=null&&MahjongSolver.isFree(step.first,row)&&MahjongSolver.isFree(step.second,row),"Legal route on generated board");
                row.remove(step.first);row.remove(step.second);
            }
        }
        float[] s1=new float[18*18*4],s2=new float[s1.length];
        for(int y=4;y<14;y++)for(int x=4;x<14;x++){s1[(y*18+x)*4]=1;s2[(y*18+x)*4+2]=1;}
        String a64=Base64.getEncoder().encodeToString(TemplateLibrary.descriptor(s1));
        String b64=Base64.getEncoder().encodeToString(TemplateLibrary.descriptor(s2));
        String pack="VITA-TEMPLATES-1\nalpha\t"+a64+"\nbeta\t"+b64+"\n";
        var refs=TemplateLibrary.load(new java.io.ByteArrayInputStream(pack.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        require(refs.identify(s1).equals("alpha"),"Reference exact identity");
        require(refs.identify(s2).equals("beta"),"Color reference identity");
        require(refs.identify(new float[s1.length]).isEmpty(),"Unknown stays unknown");
        boolean rejected=false;try{TemplateLibrary.load(new java.io.ByteArrayInputStream("wrong".getBytes()));}catch(java.io.IOException e){rejected=true;}
        require(rejected,"Reject invalid template pack");
        require(BoardObservation.trayTransition(List.of(),List.of(tile(20,400,0)),top1,.2f),"Empty tray accepts exact new tile");
        require(BoardObservation.trayTransition(List.of(tile(20,400,0)),List.of(),top1,.2f),"Matched tray clears");
        require(!BoardObservation.trayTransition(List.of(),List.of(tile(20,400,1)),top1,.2f),"Wrong tray face rejected");
        require(!BoardObservation.trayTransition(List.of(tile(20,400,0)),List.of(tile(21,400,0)),top1,.2f),"Unchanged tray rejected");
        // The same real detector used by Android runs on an artificial ARGB screen.
        int W=500,H=900;int[] pixels=new int[W*H];Arrays.fill(pixels,0xff284b35);
        for(int k=0;k<4;k++){
            int x=80+(k%2)*140,y=300+(k/2)*140;
            for(int yy=y;yy<y+80;yy++)for(int xx=x;xx<x+60;xx++)pixels[yy*W+xx]=0xfff4eedc;
            for(int yy=y+20;yy<y+60;yy++)for(int xx=x+24;xx<x+36;xx++)pixels[yy*W+xx]=0xff302010;
        }
        var frame=dev.infend.vitasolver.core.PixelVision.detect(pixels,W,H,1f,"classic",0,TemplateLibrary.empty());
        require(!frame.trayMode&&frame.tiles.size()==4,"Actual pixel pipeline finds four synthetic tiles");
        require(MahjongSolver.findMove(frame.tiles,.2f,Set.of())!=null,"Pixel pipeline produces a playable pair");
        var empty=dev.infend.vitasolver.core.PixelVision.detect(new int[W*H],W,H,1f,"classic",0,TemplateLibrary.empty());
        require(empty.tiles.isEmpty(),"No moves on blank screen");
        // A 12-tile row requires more than the previous eight-tap horizon.
        List<Tile> longRow=new ArrayList<>();
        for(int k=0;k<12;k++)longRow.add(tile(k,k*50,Math.min(k,11-k)));
        var fullTray=MahjongSolver.findTrayPlan(List.of(),longRow,.2f,Set.of());
        require(fullTray!=null&&fullTray.clearsVisibleBoard&&fullTray.cleared==6&&fullTray.taps==12,"Full visible collector route");
        require(MahjongSolver.findTrayPlan(List.of(partial),longRow,.2f,Set.of())==null,"Unreadable occupied slot prevents guessing");
        List<Tile> collectorBoard=new ArrayList<>(longRow),collectorHeld=new ArrayList<>();
        int executed=0;
        while(!collectorBoard.isEmpty()){
            var step=MahjongSolver.findTrayPlan(collectorHeld,collectorBoard,.2f,Set.of());
            require(step!=null&&MahjongSolver.isFree(step.target,collectorBoard),"Every collector step is legal");
            int match=-1;for(int k=0;k<collectorHeld.size();k++)if(MahjongSolver.pairDistance(step.target,collectorHeld.get(k))<=.2f){match=k;break;}
            List<Tile> prior=new ArrayList<>(collectorHeld);
            if(match>=0)collectorHeld.remove(match);else collectorHeld.add(step.target);
            require(collectorHeld.size()<=3,"Collector never overfills");
            require(BoardObservation.trayTransition(prior,collectorHeld,step.target,.2f),"Every simulated tray transition verifies");
            collectorBoard.remove(step.target);executed++;
        }
        require(executed==12&&collectorHeld.isEmpty(),"Collector simulation clears the board");
        // Reproduce the supplied IQ 5.2 screenshot's measured gold frame colors
        // and normalized geometry (1000 x 2200 after Android scaling).
        int ww=1000,hh=2200;int[] goldPixels=new int[ww*hh];Arrays.fill(goldPixels,0xff4c0304);
        for(int y=222;y<=375;y++)for(int x=265;x<=735;x++)
            goldPixels[y*ww+x]=(y<234||y>365||x<278||x>722)?0xffa05c23:0xff3a150a;
        require(dev.infend.vitasolver.core.PixelVision.goldCollector(goldPixels,ww,hh)!=null,"Observed gold tray recognized");
        var goldFrame=dev.infend.vitasolver.core.PixelVision.detect(goldPixels,ww,hh,1f,"auto",2,TemplateLibrary.empty());
        require(goldFrame.trayMode&&goldFrame.topOnly&&goldFrame.tray.isEmpty(),"Empty gold collector routed correctly");
        require(dev.infend.vitasolver.core.PixelVision.goldCollector(new int[ww*hh],ww,hh)==null,"Blank screen not a gold tray");
        // Exact coordinates of the confidently matched seven-bamboo faces in IQ 5.2.
        Tile bambooTop=new Tile(1,807,611,148,181,tile(1,0,7).signature);
        Tile bambooMiddle=new Tile(8,325,944,149,181,tile(8,0,7).signature);
        List<Tile> iq=List.of(bambooTop,bambooMiddle,
            new Tile(7,173,944,149,180,tile(7,0,8).signature),
            new Tile(9,477,944,149,182,tile(9,0,9).signature));
        require(!MahjongSolver.isFree(bambooMiddle,iq),"Old side rule rejects middle tile");
        require(MahjongSolver.findMove(iq,.2f,Set.of())==null,"Old solver stalls");
        var goldPlan=MahjongSolver.findTrayPlan(List.of(),iq,.28f,Set.of(),true);
        require(goldPlan!=null&&(goldPlan.target.id==1||goldPlan.target.id==8),"Gold collector can start the real observed pair");
        var goldNext=MahjongSolver.findTrayPlan(List.of(bambooTop),iq.stream().filter(x->x.id!=1).toList(),.28f,Set.of(),true);
        require(goldNext!=null&&goldNext.target.id==8,"Stored bamboo matches middle face");
        System.out.println("SolverSelfTest: passed IQ 5.2 geometry/color regression and prior tests");
    }
    private static void require(boolean c,String message){if(!c)throw new AssertionError(message);}
}
