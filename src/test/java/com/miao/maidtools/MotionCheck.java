package com.miao.maidtools;

import java.util.HashSet;
import java.util.Set;

/** Plain JDK 21 smoke test; no client or third-party animation assets needed. */
public class MotionCheck {
    private record V(double x,double y,double z) {
        V plus(V v){return new V(x+v.x,y+v.y,z+v.z);}
        V rotate(V a){
            double rx=Math.toRadians(a.x),ry=Math.toRadians(a.y),rz=Math.toRadians(a.z);
            double y1=y*Math.cos(rx)-z*Math.sin(rx),z1=y*Math.sin(rx)+z*Math.cos(rx);
            double x2=x*Math.cos(ry)+z1*Math.sin(ry),z2=z1*Math.cos(ry)-x*Math.sin(ry);
            return new V(x2*Math.cos(rz)-y1*Math.sin(rz),x2*Math.sin(rz)+y1*Math.cos(rz),z2);
        }
    }
    private static void checkReach(MaidMotion motion,double t) {
        var angles=new java.util.HashMap<String,V>();
        motion.sample(t,(key,x,y,z)->angles.put(key,new V(x,y,z)));
        if(motion==MaidMotion.BOW && t==.5 && angles.get("UpBody").x+angles.get("UpperBody").x > -45)
            throw new AssertionError("bow too shallow");
        if(!angles.containsKey("RightForeArm") && motion!=MaidMotion.STRETCH) return;
        V left=null;
        for(int side=angles.containsKey("LeftForeArm")?-1:1;side<=1;side+=2) {
            String arm=side>0?"Right":"Left";
            double base=1-motion.armBlend(t,arm+"Arm");
            V upper=angles.get(arm+"Arm").plus(new V(0,0,side*18*base));
            V elbow=new V(3.25*side,29.1,0).plus(new V(.10325*side,-5.51261,-.05).rotate(upper));
            V hand=elbow.plus(new V(.17175*side,-7.31239,.1).rotate(angles.get(arm+"ForeArm")).rotate(upper));
            boolean held=t>=.25 && t<=.75;
            if(side<0) left=hand;
            if(t>=.3 && t<=.7) {
                boolean good=switch(motion){
                    case WIPE -> hand.z< -4 && hand.y>35 && hand.y<39;
                    case THINK -> hand.z< -4 && hand.y>28.8 && hand.y<29.8;
                    case YAWN -> hand.z< -4 && hand.y>32 && hand.y<35;
                    case HIPS -> side*hand.x>4 && side*elbow.x>7 && hand.y<22;
                    default -> true;
                };
                if(!good) throw new AssertionError(motion+" at "+t+" wrist "+hand);
            }
            if(motion==MaidMotion.FOLD && side>0 && Math.abs(left.x-hand.x)<3 && Math.hypot(left.y-hand.y,left.z-hand.z)<3)
                throw new AssertionError("wrists overlap at "+t);
            if(motion==MaidMotion.STRETCH && (hand.x*side<3.25 || elbow.x*side<3.25 || held && hand.y<39))
                throw new AssertionError("stretch "+t+hand);
            if(motion==MaidMotion.WAVE && held && (hand.x<6 || hand.y<35)) throw new AssertionError("wave "+hand);
            if(motion==MaidMotion.SHELTER && held && (hand.y<39.5 || hand.z> -3.5 || hand.x>4.5))
                throw new AssertionError("shelter "+hand);
            if(t==.5) System.out.println(motion+" "+arm+" wrist "+hand);
        }
    }
    private static void fullBody(){
        double minX=100,maxX=-100,minY=100,maxY=-100,minZ=100,maxZ=-100,maxSlip=0,maxLift=0;
        for(var motion:MaidMotion.values())for(int i=0;i<=200;i++){
            double t=i/200d;
            var angles=new java.util.HashMap<String,V>();
            MaidMotion.Offset track=(key,x,y,z)->{
                if(angles.put(key,new V(x,y,z))!=null)throw new AssertionError("duplicate "+key);
                if(!(Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)))<=150))throw new AssertionError(key);
            };
            FullBodyPose.stance(motion,t,0,track,track);
            if(!angles.isEmpty())throw new AssertionError("walk override");
            FullBodyPose.stance(motion,t,1,track,track);FullBodyPose.tail(motion,t,track);motion.sample(t,track);
            if(i==0 || i==200){if(!angles.isEmpty())throw new AssertionError("endpoint");continue;}
            if(!angles.containsKey("Tail7") || !angles.containsKey("MTail"))throw new AssertionError("missing tail");
            V shift=angles.get("AllBody");
            for(int side:new int[]{-1,1}){
                String name=side==1?"Right":"Left";
                V leg=angles.get(name+"Leg"),shin=angles.get(name+"LowerLeg"),foot=angles.get(name+"Foot");
                boolean trailing=motion==MaidMotion.CURTSY && side==1;
                V sole=(trailing?new V(0,-2.45,-3.3375):new V(0,-2.55,0)).rotate(foot).plus(new V(-.1125*side,-8.7,-1.0625)).rotate(shin)
                        .plus(new V(-.2*side,-7.7,.2)).rotate(leg).plus(new V(2.4*side,-.75,0)).rotate(angles.get("DownBody"))
                        .plus(new V(-shift.x,19.7+shift.y,shift.z));
                if(trailing){
                    if(sole.y<.035 || sole.y>1.08 || (t>.35 && t<.67 && Math.abs(sole.y-.1)>.035))throw new AssertionError("toe height "+t+sole);
                    if(t==.5 && (sole.z<4 || sole.x>0 || shift.y> -3.2))throw new AssertionError("curtsy depth "+sole);
                    if(sole.x<1.9 && sole.z<2.76)throw new AssertionError("shoe overlap "+t+sole);
                    continue;
                }
                maxSlip=Math.max(maxSlip,Math.hypot(sole.x-2.0875*side,sole.z+.8625));maxLift=Math.max(maxLift,Math.abs(sole.y));
            }
            if(motion!=MaidMotion.BECKON || t<.25 || t>.75)continue;
            V hand=new V(.17175,-7.31239,.1).rotate(angles.get("RightForeArm")).plus(new V(.10325,-5.51261,-.05))
                    .rotate(angles.get("RightArm")).plus(new V(3.25,29.1,0));
            minX=Math.min(minX,hand.x);maxX=Math.max(maxX,hand.x);minY=Math.min(minY,hand.y);maxY=Math.max(maxY,hand.y);
            minZ=Math.min(minZ,hand.z);maxZ=Math.max(maxZ,hand.z);
        }
        System.out.printf("Beckon wrist X %.2f..%.2f Y %.2f..%.2f Z %.2f..%.2f; sole drift %.3f vertical %.3f%n",minX,maxX,minY,maxY,minZ,maxZ,maxSlip,maxLift);
        if(minX<6 || minY<34 || maxX-minX<5.5 || maxY-minY>2.8 || maxZ-minZ>2)throw new AssertionError("beckon must sweep sideways beside head");
        if(maxSlip>.15 || maxLift>.15)throw new AssertionError("foot drift");
    }
    private static void rhythm(){
        double last=0,speed=0,peakDown=0,peakUp=0,accel=0;
        for(int frame=1;frame<=198;frame++){
            double t=frame/198d;
            double[] y={0};FullBodyPose.stance(MaidMotion.CURTSY,t,1,(k,x,v,z)->{},(k,x,v,z)->y[0]=-v);
            double v=(y[0]-last)*60;
            accel=Math.max(accel,Math.abs(v-speed)*60);speed=v;last=y[0];
            peakDown=Math.max(peakDown,v);peakUp=Math.max(peakUp,-v);
            if(t>.49 && t<.55 && Math.abs(v)>1.3)throw new AssertionError("landing too abrupt");
        }
        System.out.printf("Curtsy descent %.2f recovery %.2f peak acceleration %.2f%n",peakDown,peakUp,accel);
        if(peakDown<5 || peakUp<4 || peakUp>=peakDown || accel>28)throw new AssertionError("rhythm");
    }
    public static void main(String[] args) {
        fullBody();
        rhythm();
        Set<String> labels=new HashSet<>();
        if(MaidMotion.WIPE.handsFree(false,true)||!MaidMotion.WIPE.handsFree(true,false)
                || MaidMotion.FOLD.handsFree(true,false)|| !MaidMotion.NO.handsFree(false,false)) throw new AssertionError("hands");
        for(var motion:MaidMotion.values()) {
            if(!labels.add(motion.label) || motion.ticks<=0) throw new AssertionError(motion);
            double[] peak={0};
            for(int i=-1;i<=201;i++) {
                double t=i/200d;
                if(t>0 && t<1) checkReach(motion,t);
                var joints=new HashSet<String>();
                motion.sample(t,(joint,x,y,z)->{
                    if(!joints.add(joint)) throw new AssertionError("duplicate joint "+joint);
                    double angle=Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)));
                    if(!Double.isFinite(angle)||angle>150 || ((t<=0.005 || t>=0.995) && angle>0.5))
                        throw new AssertionError(motion+" at "+t);
                    peak[0]=Math.max(peak[0],angle);
                });
                if((t<=0||t>=1) && !joints.isEmpty()) throw new AssertionError("outside clip");
            }
            if(peak[0]<5) throw new AssertionError("empty motion: "+motion);
        }
        System.out.println(labels.size()+" motions passed bounds, fades, unique joints and endpoints");
    }
}
