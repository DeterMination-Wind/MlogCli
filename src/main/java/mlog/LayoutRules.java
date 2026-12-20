package mlog;

import arc.math.geom.Point2;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Schematic;
import mindustry.game.Schematic.Stile;
import mindustry.world.Block;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.liquid.*;
import java.util.*;

import static mlog.Blueprints.*;

/** Checks an explicit, simultaneous routing witness. No automatic block placement. */
final class LayoutRules {
    static final int[] dx={1,0,-1,0}, dy={0,1,0,-1};

    static void verify(Schematic sc, Map<?,?> layout, Map<?,?> hardware, Map<String,Object> result) {
        int maxX=num(layout,"maxWidth",128), maxY=num(layout,"maxHeight",128);
        require(sc.width<=maxX && sc.height<=maxY,"Layout exceeds "+maxX+" x "+maxY);
        Stile[][] cells=new Stile[sc.width][sc.height];
        var processors=map(hardware.get("processors"));
        Map<?,?> limits=map(processors.get("allowed"));
        var count=new TreeMap<String,Integer>();
        var hyper=new LinkedHashSet<Stile>();
        var pipes=new ArrayList<Stile>();
        var inlets=new LinkedHashSet<Stile>();
        var reserved=new HashSet<List<Integer>>();
        for(Object p:list(layout.get("reserved"))) reserved.add(point(p));
        for(Stile t:sc.tiles){
            if(t.block instanceof LogicBlock) {
                int total=count.merge(t.block.name,1,Integer::sum);
                if(!limits.isEmpty() || processors.containsKey("allowed"))
                    require(total<=num(limits,t.block.name,0),"Processor limit exceeded for "+t.block.name);
            }
            if(t.block==Blocks.hyperProcessor) hyper.add(t);
            if(isPipe(t.block)) pipes.add(t);
            occupy(t,cells,reserved);
        }
        int virtualCount=0;
        for(Object v:list(layout.get("virtual"))){
            var row=map(v);
            Block b=Vars.content.block(str(row,"block","conduit"));
            require(isPipe(b) && b.size==1,"Expected a conduit, router or bridge");
            require(row.containsKey("x") && row.containsKey("y"),"Virtual pipe requires x and y: "+v);
            int x=number(row.get("x")), y=number(row.get("y")), r=num(row,"rotation",0);
            require(x>=0 && y>=0 && x<sc.width && y<sc.height && r>=0 && r<4,"Invalid virtual pipe "+v);
            Stile t=new Stile(b,x,y,config(row,x,y),(byte)r);
            occupy(t,cells,reserved);
            if(flag(row,"inlet")){
                require(edge(sc,t),"Inlet must touch the boundary "+point(x,y));
                inlets.add(t);
            }
            pipes.add(t);
            virtualCount++;
        }
        for(Object v:list(layout.get("inlets"))){
            var p=point(v);
            Stile t=at(cells,p.get(0),p.get(1));
            require(t!=null && pipes.contains(t) && edge(sc,t),"Invalid inlet "+v);
            inlets.add(t);
        }
        result.put("processorCounts",count);
        result.put("virtualPipeCount",virtualCount);
        if(hyper.isEmpty() && virtualCount==0) return;
        Map<Stile,Stile> outputs=new HashMap<>();
        Map<Stile,Set<Integer>> incoming=new HashMap<>();
        for(Stile t:pipes) {
            if(!(t.block instanceof LiquidBridge bridge) || t.config==null) continue;
            require(t.config instanceof Point2,"Expected a relative bridge endpoint");
            Point2 delta=(Point2)t.config;
            Stile to=at(cells,t.x+delta.x,t.y+delta.y);
            require(to!=null && to!=t && to.block==bridge && bridge.positionsValid(t.x,t.y,to.x,to.y)
                    && outputs.get(to)!=t,"Invalid bridge at "+point(t.x,t.y));
            outputs.put(t,to);
            int from=t.x==to.x?(t.y>to.y?1:3):(t.x>to.x?0:2);
            incoming.computeIfAbsent(to,k->new HashSet<>()).add(from);
        }
        for(Stile start:inlets){
            boolean canReceive=false;
            for(int d=0;d<4;d++){
                if(inside(cells,start.x+dx[d],start.y+dy[d])) continue;
                if(accept(start,d,outputs)) canReceive=true;
            }
            require(canReceive,"Inlet cannot receive from the boundary "+point(start.x,start.y));
        }
        var reached=new LinkedHashSet<>(inlets);
        var queue=new ArrayDeque<>(inlets);
        var external=new ArrayList<List<Integer>>();
        boolean power=false;
        while(!queue.isEmpty()) {
            Stile t=queue.removeFirst();
            if(hyper.contains(t)) continue;
            if(t.block==Blocks.phaseConduit) power=true;
            if(outputs.containsKey(t)){
                Stile next=outputs.get(t);
                if(reached.add(next)) queue.add(next);
                continue;
            }
            for(int d=0;d<4;d++){
                if(t.block instanceof Conduit && d!=t.rotation) continue;
                if(incoming.getOrDefault(t,Set.of()).contains(d)) continue;
                Stile dest=at(cells,t.x+dx[d],t.y+dy[d]);
                if(dest==null || !accept(dest,(d+2)%4,outputs)) continue;
                if(reached.add(dest)) queue.add(dest);
            }
        }
        for(Stile t:hyper) if(!reached.contains(t)) {
            require(edge(sc,t) && inlets.isEmpty(),"Unreachable cryofluid consumer at "+point(t.x,t.y));
            external.add(point(t.x,t.y));
        }
        result.put("externalCryoConnections",external);
        result.put("cryofluidPerSecond",Math.round(60_000d*hyper.size()*liquidRate())/1000d);
        result.put("requiresBridgePower",power);
        result.put("cryofluidCheck","connectivity");
    }
    static double liquidRate(){
        for(var consumer:Blocks.hyperProcessor.consumers)
            if(consumer instanceof mindustry.world.consumers.ConsumeLiquid l && l.liquid==mindustry.content.Liquids.cryofluid)
                return l.amount;
        return 0;
    }
    static boolean isPipe(Block b){
        return b instanceof LiquidBridge || b instanceof Conduit || b instanceof LiquidRouter;
    }
    static boolean accept(Stile dest,int from,Map<Stile,Stile> outputs){
        if(dest.block==Blocks.hyperProcessor || dest.block instanceof LiquidRouter) return true;
        if(dest.block instanceof Conduit) return from!=dest.rotation;
        Stile target=outputs.get(dest);
        return target!=null && (Integer.signum(target.x-dest.x)!=dx[from] || Integer.signum(target.y-dest.y)!=dy[from]);
    }
    static boolean edge(Schematic sc,Stile t){
        int left=t.x+offset(t.block), bottom=t.y+offset(t.block);
        return left==0 || bottom==0 || left+t.block.size==sc.width || bottom+t.block.size==sc.height;
    }
    static boolean inside(Stile[][] cells,int x,int y){return x>=0 && x<cells.length && y>=0 && y<cells[0].length;}
    static Stile at(Stile[][] cells,int x,int y){return inside(cells,x,y)?cells[x][y]:null;}
    static void occupy(Stile t,Stile[][] cells,Set<List<Integer>> reserved){
        int left=t.x+offset(t.block), bottom=t.y+offset(t.block);
        for(int x=left;x<left+t.block.size;x++) for(int y=bottom;y<bottom+t.block.size;y++){
            require(inside(cells,x,y),"Out of bounds "+point(x,y)+" "+t.block.name);
            require(cells[x][y]==null && !reserved.contains(point(x,y)),"Overlap at "+point(x,y)+" "+t.block.name);
            cells[x][y]=t;
        }
    }
}
