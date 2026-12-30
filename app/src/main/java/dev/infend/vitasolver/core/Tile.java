package dev.infend.vitasolver.core;

public final class Tile {
    public final int id;
    public final int x, y, width, height;
    public final float[] signature;
    /** IDs of observed tiles above this face; never inferred from a hidden symbol. */
    public final int[] covers;
    /** Partial components can constrain geometry but cannot be tapped. */
    public final boolean tappable;
    public final String reference;

    public Tile(int id, int x, int y, int width, int height, float[] signature) {
        this(id,x,y,width,height,signature,new int[0],true);
    }
    public Tile(int id,int x,int y,int width,int height,float[] signature,int[] covers,boolean tappable){
        this(id,x,y,width,height,signature,covers,tappable,"");
    }
    public Tile(int id,int x,int y,int width,int height,float[] signature,int[] covers,boolean tappable,String reference){
        this.id=id;this.x=x;this.y=y;this.width=width;this.height=height;
        this.signature=signature;this.covers=covers.clone();this.tappable=tappable;this.reference=reference==null?"":reference;
    }

    public int centerX() {return x+width/2;}
    public int centerY() {return y+height/2;}
}
