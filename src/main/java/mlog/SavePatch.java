package mlog;

import arc.util.io.Reads;
import mindustry.Vars;
import mindustry.ctype.ContentType;
import mindustry.io.TypeIO;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.MemoryBlock;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

import static mlog.Blueprints.*;

/**
 * Structural MSAV reader. The edit path copies opaque patch, entity and game state sections
 * byte-for-byte, replacing only the selected building's compressed code and its length fields.
 */
final class SavePatch {
    private final byte[] raw;
    private final DataInputStream in;
    private int version, regionStart, regionSize;
    private List<Integer> selected;
    private byte[] changed;
    private String code;
    private final Map<String,Object> result=new LinkedHashMap<>();
    private final List<Map<String,Object>> tiles=new ArrayList<>();
    private final List<String> blocks=new ArrayList<>();

    private SavePatch(byte[] bytes){
        raw=bytes;
        in=new DataInputStream(new ByteArrayInputStream(bytes));
    }
    static Map<String,Object> run(String action, Map<String,Object> req) throws Exception {
        require(action.equals("inspect")||action.equals("edit"),"Use map inspect or map edit");
        String input=str(req,"input","");
        require(!input.isBlank(),"Supply a .msav file");
        Path src=Path.of(input);
        byte[] bytes;
        try(var data=new InflaterInputStream(Files.newInputStream(src))){
            int limit=128*1024*1024;
            bytes=data.readNBytes(limit+1);
            require(bytes.length<=limit,"Inflated map exceeds 128 MiB");
        }
        var map=new SavePatch(bytes);
        if(action.equals("edit")) {
            map.selected=point(req.get("processor"));
            map.code=replacement(req);
        }
        map.parse(flag(req,"terrain"));
        if(map.selected!=null) {
            require(map.changed!=null,"No processor at "+map.selected);
            var reread=new SavePatch(map.changed);
            reread.parse(flag(req,"terrain"));
            require(reread.tiles.equals(map.tiles),"Map readback mismatch");
            var out=new ByteArrayOutputStream();
            try(var zip=new DeflaterOutputStream(out)){zip.write(map.changed);}
            write(req,map.result,out.toByteArray());
            map.result.put("modified",map.selected);
        }
        return map.result;
    }

    private int pos() throws IOException { return raw.length-in.available(); }
    private int length() throws IOException {
        int n=in.readInt();
        require(n>=0 && n<=in.available(),"Truncated save region at "+pos());
        return n;
    }
    private void skipRegion() throws IOException { in.skipNBytes(length()); }

    private void parse(boolean terrain) throws Exception {
        require(in.readInt()==0x4d534156,"Invalid MSAV header");
        version=in.readInt();
        require(version>=6 && version<=13,"Unsupported MSAV revision "+version);
        result.put("saveVersion",version);
        int size=length(), end=pos()+size;
        for(int n=in.readUnsignedShort();n>0;n--){
            String key=in.readUTF(), text=in.readUTF();
            if(Set.of("mapname","name","description","build","wave","playtime","timestamp","mods").contains(key))
                result.put(key,text);
        }
        require(end==pos(),"Invalid MSAV metadata");
        if(version>=12) skipRegion();
        size=length();
        end=pos()+size;
        for(int n=in.readUnsignedByte();n>0;n--){
            int type=in.readUnsignedByte(), count=in.readUnsignedShort();
            for(int j=0;j<count;j++){
                String value=in.readUTF();
                if(type==ContentType.block.ordinal()) blocks.add(value);
            }
        }
        require(end==pos() && !blocks.isEmpty(),"Missing content mapping");
        if(version==11) skipRegion();
        regionStart=pos();
        regionSize=length();
        end=pos()+regionSize;
        int w=in.readUnsignedShort(),h=in.readUnsignedShort();
        require(w>0&&h>0&&(long)w*h<=16_777_216,"Invalid map size");
        result.put("width",w);
        result.put("height",h);
        var runs=new ArrayList<List<Object>>();
        for(int i=0;i<w*h;){
            String floor=blockName(), overlay=blockName();
            int count=in.readUnsignedByte()+1;
            if(terrain){
                require(runs.size()<500_000,"Too many terrain runs; inspect without --terrain");
                runs.add(List.of(floor,overlay,count));
            }
            i+=count;
            require(i<=w*h,"Invalid terrain run");
        }
        if(terrain) result.put("terrain",runs);
        int shortSize=version<10?2:4;
        for(int i=0;i<w*h;i++){
            String name=blockName();
            int flags=in.readUnsignedByte();
            if((flags&4)!=0) in.skipNBytes(7);
            if((flags&1)==0) {
                if(version<10 && (flags&2)!=0) in.skipNBytes(1);
                else if((flags&4)==0) i+=in.readUnsignedByte();
                require(i<w*h,"Invalid block run");
                continue;
            }
            if(!in.readBoolean()) continue;
            int chunkPos=pos();
            int len=version<10?in.readUnsignedShort():length();
            require(len>=7 && len<=end-pos(),"Invalid block length");
            int chunkEnd=pos()+len;
            int x=i%w,y=i/w;
            var tile=describe(name,x,y);
            tile.put("team",raw[pos()+6]&255);
            tile.put("rotation",raw[pos()+5]&127);
            require(tiles.size()<250_000,"Too many buildings");
            tiles.add(tile);
            var b=Vars.content.block(name);
            if(b instanceof LogicBlock proc) {
                int revision=skipBase();
                require(revision>=1 && revision<=5,"Unsupported processor revision "+revision);
                int offset=pos(), oldSize=length();
                require(oldSize<=chunkEnd-pos(),"Logic config outside building");
                var config=decode(in.readNBytes(oldSize));
                if(point(x,y).equals(selected)){
                    require(changed==null,"Duplicate map processor");
                    byte[] replacement=encode(code,config.links(),proc);
                    byte[] patched=new byte[raw.length+replacement.length-oldSize];
                    System.arraycopy(raw,0,patched,0,offset);
                    ByteBuffer data=ByteBuffer.wrap(patched);
                    int diff=replacement.length-oldSize;
                    data.putInt(regionStart,regionSize+diff);
                    if(shortSize==2){
                        require(len+diff<=65535,"Legacy block exceeds 65535 bytes");
                        data.putShort(chunkPos,(short)(len+diff));
                    }else data.putInt(chunkPos,len+diff);
                    data.position(offset);
                    data.putInt(replacement.length).put(replacement);
                    data.put(raw,pos(),raw.length-pos());
                    changed=patched;
                    config=decode(replacement);
                }
                config.describe(tile,0,0);
                tile.put("world",proc.privileged);
                tile.put("defaultIpt",proc.instructionsPerTick);
            } else if(b instanceof MemoryBlock){
                int revision=skipBase();
                int n=in.readInt();
                require(n>=0 && n<=65536 && n<=chunkEnd-pos(),"Invalid memory size");
                Map<String,Object> memory=new LinkedHashMap<>();
                var reads=new Reads(in);
                for(int k=0;k<n;k++){
                    Object val=revision==0?in.readDouble():TypeIO.readObjectBoxed(reads,true);
                    if(val instanceof Number number && number.doubleValue()!=0 && Double.isFinite(number.doubleValue()))
                        memory.put(String.valueOf(k),val);
                    else if(val instanceof Boolean || val instanceof String) memory.put(String.valueOf(k),val);
                }
                tile.put("memory",memory);
            }
            require(pos()<=chunkEnd,"Invalid block body "+name);
            in.skipNBytes(chunkEnd-pos());
        }
        require(pos()==end,"Invalid map region length");
        skipRegion(); // entities
        if(version>=8) skipRegion(); // markers
        if(version>=7) skipRegion(); // custom
        require(pos()==raw.length,"Unexpected save extension");
        result.put("tiles",tiles);
        result.put("ok",true);
    }

    private String blockName() throws IOException {
        int id=in.readUnsignedShort();
        require(id<blocks.size(),"Invalid block reference "+id);
        return blocks.get(id);
    }

    /** Mirrors BuildingComp.readBase without creating a live world or resolving entity pointers. */
    private int skipBase() throws IOException {
        int revision=in.readUnsignedByte();
        in.skipNBytes(4);
        int rotation=in.readUnsignedByte();
        in.readUnsignedByte();
        require((rotation&128)!=0,"Legacy building lacks module flags");
        int base=in.readUnsignedByte();
        require(base>=2 && base<=4,"Unsupported building revision "+base);
        in.readBoolean();
        int modules=in.readUnsignedByte();
        if((modules&1)!=0) in.skipNBytes(6L*in.readUnsignedShort());
        if((modules&2)!=0) in.skipNBytes(4L*in.readUnsignedShort()+4);
        if((modules&4)!=0) in.skipNBytes(6L*in.readUnsignedShort());
        if((modules&16)!=0) in.skipNBytes(8);
        if((modules&32)!=0) in.skipNBytes(4);
        in.skipNBytes(base<=2?1:2);
        if(base==4) in.skipNBytes(8);
        return revision;
    }
}
