package dev.infend.vitasolver.core;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;
/** Quantized descriptors from Vita 3.23.0. Ambiguous glyphs remain unidentified. */
public final class TemplateLibrary {
    public static final int MAX_BYTES=256*1024;
    private final List<Entry> entries;
    private static final int S=18,D=8;
    // 65536 exact packed-byte combinations; avoid four per-channel calculations per comparison.
    private static final byte[] DIFF=new byte[65536],INK=new byte[65536];
    static{
        for(int a=0;a<256;a++)for(int b=0;b<256;b++){
            int diff=0,ink=0;
            for(int c=0;c<4;c++){int x=(a>>(2*c))&3,y=(b>>(2*c))&3;diff+=Math.abs(x-y);ink+=Math.max(x,y);}
            DIFF[(a<<8)|b]=(byte)diff;INK[(a<<8)|b]=(byte)ink;
        }
    }
    private final Map<String,String> cache=new LinkedHashMap<String,String>(256,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,String> e){return size()>2048;}
    };
    private static final class Entry {
        final String name;final byte[] data;
        Entry(String n,byte[] d){name=n;data=d;}
    }
    private TemplateLibrary(List<Entry> e){entries=e;}
    public static TemplateLibrary empty(){return new TemplateLibrary(List.of());}
    public int size(){return entries.size();}
    public static byte[] readLimited(InputStream in) throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] chunk=new byte[8192];int n;
        while((n=in.read(chunk))!=-1){if(out.size()+n>MAX_BYTES)throw new IOException("Слишком большой файл эталонов");out.write(chunk,0,n);}
        return out.toByteArray();
    }
    public static TemplateLibrary loadCompressed(InputStream in) throws IOException{
        byte[] encoded=readLimited(in);
        try(GZIPInputStream gzip=new GZIPInputStream(new ByteArrayInputStream(Base64.getMimeDecoder().decode(encoded)))){return load(gzip);}
        catch(IllegalArgumentException e){throw new IOException("Повреждённый архив эталонов",e);}
    }
    public static TemplateLibrary load(InputStream in) throws IOException{
        try(BufferedReader r=new BufferedReader(new StringReader(new String(readLimited(in),StandardCharsets.UTF_8)))){
            if(!"VITA-TEMPLATES-1".equals(r.readLine()))throw new IOException("Неизвестный формат эталонов");
            List<Entry> list=new ArrayList<>();String line;
            while((line=r.readLine())!=null){
                if(line.isBlank())continue;
                String[] p=line.split("\\t",-1);
                if(p.length!=2||!p[0].matches("[A-Za-z0-9_.-]{1,100}"))throw new IOException("Некорректная запись эталона");
                byte[] data;
                try{data=Base64.getDecoder().decode(p[1]);}catch(IllegalArgumentException e){throw new IOException("Повреждённые признаки",e);}
                if(data.length!=64||list.size()>=2048)throw new IOException("Некорректный размер эталона");
                list.add(new Entry(p[0],data));
            }
            if(list.isEmpty())throw new IOException("Пустая библиотека");
            return new TemplateLibrary(list);
        }
    }
    public static byte[] descriptor(float[] sig){
        if(sig.length!=S*S*4)return null;
        int x0=S,y0=S,x1=0,y1=0,count=0;
        for(int y=0;y<S;y++)for(int x=0;x<S;x++){
            int p=(y*S+x)*4;
            if(Math.max(Math.max(sig[p],sig[p+1]),Math.max(sig[p+2],sig[p+3]))>.15f){
                x0=Math.min(x0,x);x1=Math.max(x1,x+1);y0=Math.min(y0,y);y1=Math.max(y1,y+1);count++;
            }
        }
        if(count<3)return null;
        byte[] out=new byte[D*D];
        for(int y=0;y<D;y++)for(int x=0;x<D;x++){
            double fx=Math.max(x0,Math.min(x1-1,x0+(x1-x0)*(x+.5)/D-.5));
            double fy=Math.max(y0,Math.min(y1-1,y0+(y1-y0)*(y+.5)/D-.5));
            int xa=(int)fx,ya=(int)fy,xb=Math.min(x1-1,xa+1),yb=Math.min(y1-1,ya+1);
            double dx=fx-xa,dy=fy-ya;int packed=0;
            for(int c=0;c<4;c++){
                double v=(sig[(ya*S+xa)*4+c]*(1-dx)+sig[(ya*S+xb)*4+c]*dx)*(1-dy)
                    +(sig[(yb*S+xa)*4+c]*(1-dx)+sig[(yb*S+xb)*4+c]*dx)*dy;
                packed|=(Math.min(3,Math.max(0,(int)Math.floor(v*3+.5)))<<(2*c));
            }
            out[y*D+x]=(byte)packed;
        }
        return out;
    }
    public static float packedDistance(byte[] a,byte[] b){
        if(a.length!=64||b.length!=64)return 1f;
        int diff=0,ink=0;
        for(int i=0;i<a.length;i++){
            int key=((a[i]&255)<<8)|(b[i]&255);
            diff+=DIFF[key];ink+=INK[key];
        }
        return ink<4?1f:(float)diff/ink;
    }
    public synchronized String identify(float[] sig){
        byte[] query=descriptor(sig);if(query==null||entries.isEmpty())return "";
        String key=Base64.getEncoder().encodeToString(query);
        String cached=cache.get(key);if(cached!=null)return cached;
        Entry best=null;float first=Float.MAX_VALUE,second=Float.MAX_VALUE;
        float[] scores=new float[entries.size()];
        for(int i=0;i<entries.size();i++){Entry e=entries.get(i);float d=packedDistance(query,e.data);scores[i]=d;if(d<first){first=d;best=e;}}
        if(best!=null)for(int i=0;i<entries.size();i++)if(!entries.get(i).name.equals(best.name))second=Math.min(second,scores[i]);
        String identity=best!=null&&first<=.20f&&second-first>=.10f?best.name:"";
        cache.put(key,identity);return identity;
    }
}
