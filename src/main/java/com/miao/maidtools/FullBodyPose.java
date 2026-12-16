package com.miao.maidtools;

/** Original additive follow-through. Measurements are in model units, angles in degrees. */
public final class FullBodyPose {
    private FullBodyPose(){}
    private static final String[] TAIL={"Tail","Tail2","Tail3","Tail4","Tail5","Tail6","Tail7"};
    private static double smooth(double v){double x=Math.clamp(v,0,1);return x*x*(3-2*x);}
    static double dip(double t){return smooth((t-.13)/.3)*smooth((.89-t)/.31);}
    // Minimum-jerk transitions: both velocity and acceleration vanish at each end.
    static double ease(double t,double from,double to){
        double x=Math.clamp((t-from)/(to-from),0,1);
        return x*x*x*(10+x*(-15+6*x));
    }
    static double phrase(double t,double a,double b,double c,double d){
        return ease(t,a,b)*(1-ease(t,c,d));
    }
    static double curtsey(double t){
        // A small yielding motion at the bottom, then a longer, softer recovery.
        return phrase(t,.204,.492,.55,.845)-.055*phrase(t,.474,.567,.578,.747);
    }
    static double sleeves(double t){return phrase(t,.045,.335,.715,.994);}
    public static void tail(MaidMotion motion,double t,MaidMotion.Offset pose){
        if(!(t>0 && t<1))return;
        double amplitude=switch(motion){
            case WAG->26;case WAVE,BECKON,SHAKE->17;case TILT,STRETCH,CHILL,HIPS->11;
            case THINK,YAWN,FOLD,BOW,CURTSY->6;default->8;
        };
        double cycles=switch(motion){case WAG->3;case WAVE,BECKON,SHAKE,CHILL->2;default->1;};
        double phase=t*2*Math.PI*cycles;
        double fade=smooth(t/.19)*smooth((1-t)/.23);
        if(motion==MaidMotion.CURTSY){
            fade=phrase(t,.08,.38,.7,1);
            phase=2*Math.PI*ease(t,.045,1);
        }
        // MTail precedes the rig's pre-rotated root, so yaw here is a horizontal sweep.
        double lift=motion==MaidMotion.CURTSY?10*curtsey(t-.025):0;
        pose.rotate("MTail",-amplitude*.22*fade-lift,amplitude*fade*Math.sin(phase),0);
        for(int i=0;i<TAIL.length;i++){
            double lag=phase-.38*(i+1),weight=amplitude*fade;
            double wave=weight*Math.sin(lag)*(i<3?.12:.19);
            pose.rotate(TAIL[i],weight*.07*Math.cos(lag),i==0?wave:0,i==0?0:wave);
        }
    }

    /** Symmetric knee bend and ankle counter-rotation; translate the pelvis to keep soles planted. */
    public static void stance(MaidMotion motion,double t,double weight,MaidMotion.Offset pose,MaidMotion.Offset position){
        if(!(t>0 && t<1 && weight>0))return;
        if(motion==MaidMotion.CURTSY){curtsyStance(t,weight,pose,position);return;}
        double turn=t*2*Math.PI,fade=weight*smooth(Math.min(t,1-t)/.26);
        double shift=fade*switch(motion){
            case BECKON,WAVE->.78+.19*Math.sin(2*turn);
            case WAG,SHAKE->.78*Math.sin(2*turn);
            case HIPS,THINK,TILT->-.95;
            case SHELTER,WIPE,POINT,NO->.50;
            case FOLD,YAWN->-.6;
            default->0;
        };
        double bend=switch(motion){
            case BOW->11*weight*dip(t);
            case STRETCH->9*fade*(1-smooth((t-.17)/.22));
            case SHAKE,CHILL->fade*(7+3*Math.sin(3*turn));
            case WAG,WAVE,BECKON->fade*(6-3*Math.cos(2*turn));
            case STROKE,PAT,PRESENT,OFFER,ACCEPT->3*fade;
            default->4*fade;
        };
        double hipYaw=shift*3.5;
        double roll=-Math.toDegrees(Math.atan2(shift,16.4));
        // The two links are 7.7 and 8.7 units. Match the opposing shin projection.
        double shin=Math.toDegrees(Math.asin(7.7/8.7*Math.sin(Math.toRadians(bend))));
        double height=7.7*Math.cos(Math.toRadians(bend))+8.7*Math.cos(Math.toRadians(shin))
                +.2*Math.sin(Math.toRadians(bend))+1.0625*Math.sin(Math.toRadians(shin));
        // TLM negates model position X when constructing the bone matrix.
        position.rotate("AllBody",-shift,height*Math.cos(Math.toRadians(roll))-16.4,0);
        pose.rotate("DownBody",0,hipYaw,0);
        pose.rotate("MUpBody",0,-hipYaw*.72,-shift*2.3);
        leg("Right",1,bend,shin,roll,hipYaw,pose);
        leg("Left",-1,bend,shin,roll,hipYaw,pose);
    }
    private static void curtsyStance(double t,double w,MaidMotion.Offset pose,MaidMotion.Offset position){
        double load=phrase(t,0,.222,.795,1),depth=curtsey(t);
        double step=phrase(t,.107,.345,.685,.925);
        double cross=phrase(t,.257,.41,.636,.766);
        double heel=phrase(t,.075,.266,.758,.958);
        double air=.87*phrase(t,.093,.194,.215,.342)+.61*phrase(t,.676,.774,.787,.923);
        double shift=-w*(1.31*load+.36*depth),drop=w*(.33*load+3.15*depth);
        position.rotate("AllBody",-shift,-drop,0);
        pose.rotate("DownBody",0,0,0);
        pose.rotate("MUpBody",0,5*load*w,-2.6*load*w);
        // Left sole stays planted. Right toe travels back before crossing in, then returns last.
        double blend=phrase(t,0,.075,.94,1)*w;
        curtsyLeg("Left",-1,shift,drop,0,0,0,0,blend,pose);
        curtsyLeg("Right",1,shift,drop,-2.65*cross*w,8.6*step*w,air*w,32*heel*w,blend,pose);
    }
    private static void curtsyLeg(String side,int sign,double shift,double drop,double cross,double back,
                                  double air,double pitch,double blend,MaidMotion.Offset pose){
        // Target the front edge of the shoe, not the ankle: raising the heel must not sink the toe.
        double p=Math.toRadians(pitch),s=Math.sin(p),c=Math.cos(p);
        double x0=-.3125*sign,x=x0+cross-shift;
        double y=16.4-drop-air-3.3375*s+2.45*(1-c);
        double z=-.8625+back-2.45*s-3.3375*(1-c);
        double h=Math.sqrt(y*y+x*x-x0*x0);
        double roll=Math.atan2(x,y)-Math.atan2(x0,h);
        double a=Math.hypot(7.7,.2),b=Math.hypot(8.7,1.0625);
        double knee=Math.acos(Math.clamp((h*h+z*z-a*a-b*b)/(2*a*b),-1,1));
        double thigh=Math.atan2(-z,h)+Math.atan2(b*Math.sin(knee),a+b*Math.cos(knee));
        double shin=thigh-knee-Math.atan2(1.0625,8.7);
        thigh+=Math.atan2(.2,7.7);
        // Blend through the near-straight bind pose without snapping the knee branch.
        double k=blend;
        double rest=Math.atan2(.8625,16.4);
        thigh-=2*(rest+Math.atan2(.2,7.7))*(1-k);
        shin+=2*(Math.atan2(1.0625,8.7)-rest)*(1-k);
        pose.rotate(side+"Leg",Math.toDegrees(thigh),0,Math.toDegrees(roll));
        pose.rotate(side+"LowerLeg",Math.toDegrees(shin-thigh),0,0);
        // Invert shin roll/pitch in ZYX order, then point the trailing shoe down.
        double rx=Math.atan2(-Math.sin(shin)*Math.cos(roll),Math.cos(shin))-p;
        double ry=-Math.asin(Math.sin(shin)*Math.sin(roll));
        double rz=Math.atan2(-Math.cos(shin)*Math.sin(roll),Math.cos(roll));
        pose.rotate(side+"Foot",Math.toDegrees(rx),Math.toDegrees(ry),Math.toDegrees(rz));
    }
    private static void leg(String side,int sign,double bend,double shin,double roll,double yaw,MaidMotion.Offset pose){
        double step=-sign*yaw*2.4/16.4;
        pose.rotate(side+"Leg",bend+step,-yaw,roll);
        pose.rotate(side+"LowerLeg",-bend-shin,0,0);
        pose.rotate(side+"Foot",shin-step,0,-roll);
    }
}
