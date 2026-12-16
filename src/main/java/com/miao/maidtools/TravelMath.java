package com.miao.maidtools;

import java.util.*;
import java.util.function.BiPredicate;

/** Bounded surface route. Diagonal steps cannot cut a blocked corner. */
final class TravelMath {
    enum Seat { DRIVE, SWAP, RELEASE }
    static Seat seat(boolean boat,int riders,boolean first,boolean second,boolean ownerFirst,boolean joiningPlayer){
        if(riders==1 && first)return Seat.DRIVE;
        if(!boat || riders!=2)return Seat.RELEASE;
        if(first)return Seat.DRIVE;
        return second && (ownerFirst || joiningPlayer)?Seat.SWAP:Seat.RELEASE;
    }
    record Cell(int x,int z){double distance(Cell other){return Math.hypot(x-other.x,z-other.z);}}
    record Landing(int x,int y,int z,double distance){}
    /** Prefer a nearby normal-height bank, then a small step up/down; reject cliffs. */
    static Landing chooseLanding(Iterable<Landing> candidates,int referenceY,boolean boat){
        Landing best=null;int bestPriority=99;double bestDistance=Double.MAX_VALUE;
        for(var p:candidates){
            int dy=p.y-referenceY;
            int priority;
            if(boat){
                if(dy<0 || dy>3)continue;
                priority=switch(dy){case 1->0;case 2->1;case 0->2;default->3;};
            }else{
                if(dy<-1 || dy>2)continue;
                priority=switch(dy){case 0->0;case 1->1;case -1->2;default->3;};
            }
            if(priority<bestPriority || priority==bestPriority && p.distance<bestDistance){
                best=p;bestPriority=priority;bestDistance=p.distance;
            }
        }
        return best;
    }
    record Node(Cell at,double cost,double score){}
    static Cell dock(Cell start,BiPredicate<Integer,Integer> open,BiPredicate<Integer,Integer> shore){
        var queue=new ArrayDeque<Cell>();var seen=new HashSet<Cell>();queue.add(start);seen.add(start);
        for(int budget=900;budget>0 && !queue.isEmpty();budget--){
            var c=queue.remove();if(shore.test(c.x,c.z))return c;
            for(int i=0;i<4;i++){
                var n=new Cell(c.x+(i==0?1:i==1?-1:0),c.z+(i==2?1:i==3?-1:0));
                if(seen.add(n) && n.distance(start)<=16 && open.test(n.x,n.z))queue.add(n);
            }
        }
        return null;
    }
    static Cell heading(Cell start,double yaw,BiPredicate<Integer,Integer> open){
        double r=Math.toRadians(yaw);Cell far=null;
        for(int i=1;i<=24;i++){
            int x=start.x+(int)Math.round(-Math.sin(r)*i),z=start.z+(int)Math.round(Math.cos(r)*i);
            if(Math.hypot(x-start.x,z-start.z)>24 || !open.test(x,z))break;
            if(i>=4)far=new Cell(x,z);
        }
        return far;
    }
    static boolean returnInRange(double dx,double dy,double dz){return Math.abs(dy)<=2 && dx*dx+dy*dy+dz*dz<=48*48;}
    static List<Cell> path(Cell start,Cell goal,double radius,BiPredicate<Integer,Integer> open){
        var frontier=new PriorityQueue<Node>(Comparator.comparingDouble(Node::score));
        var parent=new HashMap<Cell,Cell>();var dist=new HashMap<Cell,Double>();var pass=new HashMap<Cell,Boolean>();
        java.util.function.Predicate<Cell> ok=c->c.distance(start)<=48 && pass.computeIfAbsent(c,k->open.test(k.x,k.z));
        frontier.add(new Node(start,0,start.distance(goal)));dist.put(start,0d);
        for(int budget=420;budget>0 && !frontier.isEmpty();budget--){
            var node=frontier.poll();var c=node.at;if(node.cost>dist.get(c))continue;
            if(c.distance(goal)<=radius){
                var out=new ArrayList<Cell>();while(!c.equals(start)){out.add(c);c=parent.get(c);}Collections.reverse(out);return out;
            }
            for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
                if(dx==0 && dz==0)continue;
                var n=new Cell(c.x+dx,c.z+dz);double cost=node.cost+Math.hypot(dx,dz);
                if(cost>=dist.getOrDefault(n,Double.MAX_VALUE) || !ok.test(n))continue;
                if(dx!=0 && dz!=0 && (!ok.test(new Cell(c.x+dx,c.z)) || !ok.test(new Cell(c.x,c.z+dz))))continue;
                dist.put(n,cost);parent.put(n,c);frontier.add(new Node(n,cost,cost+n.distance(goal)));
            }
        }
        return null;
    }
    static double turn(double yaw,double dx,double dz){
        double delta=Math.IEEEremainder(Math.toDegrees(Math.atan2(-dx,dz))-yaw,360);
        return yaw+Math.clamp(delta,-12,12);
    }
    static double speed(double speed,double remaining,double alignment){
        double target=Math.clamp(remaining*.085,0,.29)*Math.max(0,alignment);
        return speed+Math.clamp(target-speed,-.07,.026);
    }
}
