package com.miao.maidtools;
import static com.miao.maidtools.TravelMath.*;
import java.util.List;
public class TravelMathCheck {
    public static void main(String[] args){
        if(seat(true,2,true,false,false,false)!=Seat.DRIVE || seat(true,2,false,true,true,false)!=Seat.SWAP
                || seat(true,2,false,true,false,true)!=Seat.SWAP || seat(true,2,false,true,false,false)!=Seat.RELEASE
                || seat(false,2,true,false,false,false)!=Seat.RELEASE || seat(true,1,false,false,true,true)!=Seat.RELEASE)
            throw new AssertionError("driver/passenger ownership");
        Cell origin=new Cell(0,0),end=new Cell(10,0);
        var landings=List.of(new Landing(0,60,0,1),new Landing(1,61,0,2),new Landing(2,62,0,1),new Landing(3,63,0,1),new Landing(4,64,0,1));
        if(chooseLanding(landings,60,true).y()!=61 || chooseLanding(landings,60,false).y()!=60
                || chooseLanding(List.of(new Landing(0,64,0,1)),60,true)!=null || chooseLanding(List.of(),60,false)!=null
                || chooseLanding(List.of(new Landing(0,60,0,2),new Landing(0,61,0,1)),60,true).y()!=61)throw new AssertionError("landing priority");
        if(chooseLanding(List.of(new Landing(0,62,0,1)),60,true).y()!=62 || chooseLanding(List.of(new Landing(0,63,0,1)),60,true).y()!=63
                || chooseLanding(List.of(new Landing(0,59,0,1)),60,false).y()!=59)throw new AssertionError("bank height tolerance");
        if(!returnInRange(48,0,0) || returnInRange(48,1,0) || returnInRange(3,3,4))throw new AssertionError("return limits");
        for(int yaw=0;yaw<360;yaw++)if(heading(origin,yaw,(x,z)->true).distance(origin)>24)throw new AssertionError("diagonal range");
        if(!heading(origin,90,(x,z)->x> -9).equals(new Cell(-8,0)) || heading(origin,0,(x,z)->z<3)!=null
                || !heading(origin,180,(x,z)->true).equals(new Cell(0,-24)))throw new AssertionError("heading clearance");
        var dock=dock(origin,(x,z)->x!=2,(x,z)->x==3 && z==0 || x==0 && z==6);
        if(!new Cell(0,6).equals(dock) || dock(origin,(x,z)->true,(x,z)->x==17)!=null)throw new AssertionError("reachable shore");
        var route=path(origin,end,0,(x,z)->x!=5 || z==4);
        if(route==null || !route.contains(new Cell(5,4)) || !route.getLast().equals(end))throw new AssertionError("gap");
        if(path(origin,new Cell(1,1),0,(x,z)->x==z)!=null)throw new AssertionError("cut corner");
        if(path(origin,new Cell(60,0),0,(x,z)->true)!=null)throw new AssertionError("range");
        if(!path(origin,new Cell(1,0),2,(x,z)->false).isEmpty())throw new AssertionError("arrival");
        if(Math.abs(turn(179,.01,-1)-179)>2 || turn(0,1,0)!=-12)throw new AssertionError("yaw");
        double v=0;for(int i=0;i<40;i++)v=speed(v,20,1);
        if(v>.29 || v<.28)throw new AssertionError("speed");
        for(int i=0;i<6;i++)v=speed(v,0,1);if(v!=0)throw new AssertionError("braking");
        System.out.println("Travel: detour, corner clearance, bounds, arrival, yaw wrap and braking passed");
    }
}
