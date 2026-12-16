package com.miao.maidtools;

/** Degrees in the renderer's local ZYX axes. Raised arms blend to a pose instead of stacking on idle. */
public enum MaidMotion {
    NOD("点头",26), TILT("歪头",36), WAVE("挥手",48), SHELTER("遮雨",56),
    CHILL("搓手",46), SHAKE("甩水",34), STRETCH("伸懒腰",60), BOW("鞠躬",46),
    WIPE("擦汗",48), YAWN("打哈欠",62), HIPS("叉腰",54), NO("摇头",32),
    FOLD("抱臂",66), THINK("托腮",64), PAT("摸头",40), STROKE("轻抚",40),
    POINT("指路",42), OFFER("递出",42), ACCEPT("接过",38), PRESENT("献上",48), BECKON("招手",46),
    WAG("摇尾巴",64), CURTSY("屈膝礼",66);

    public final String label;
    public final int ticks;
    MaidMotion(String label,int ticks){this.label=label;this.ticks=ticks;}

    public static final java.util.List<String> COMMANDS=java.util.stream.Stream.concat(
            java.util.Arrays.stream(values()).map(m->m.label),java.util.stream.Stream.of("收起物品","收起食物","停止")).toList();

    public boolean handsFree(boolean rightEmpty,boolean leftEmpty) {
        return switch(this) {
            case WIPE,YAWN,THINK,PAT,STROKE,POINT,OFFER,BECKON,WAVE -> rightEmpty;
            case FOLD,HIPS,ACCEPT,PRESENT,CURTSY,STRETCH -> rightEmpty && leftEmpty;
            default -> true;
        };
    }

    @FunctionalInterface public interface Offset { void rotate(String joint,double x,double y,double z); }
    private static double ease(double t) {
        double u=Math.clamp(t,0,1);
        return u*u*(3-2*u);
    }
    public double armBlend(double t,String joint) {
        if(this==BECKON && joint.equals("RightHand"))return ease(Math.min(t,1-t)/.22);
        if(!joint.endsWith("Arm")) return 0;
        return switch(this) {
            case BECKON -> ease(Math.min(t,1-t)/.21);
            case CURTSY -> FullBodyPose.sleeves(t);
            case WAVE,SHELTER,STRETCH -> ease(Math.min(t,1-t)*4);
            case WIPE,YAWN,HIPS,THINK,FOLD,PAT,STROKE,POINT,OFFER,ACCEPT,PRESENT -> ease(raise(t,joint.startsWith("Left")));
            default -> 0;
        };
    }

    private double raise(double t,boolean left) {
        // Fold one sleeve above the other; release the lower sleeve first.
        double delay=this==FOLD && left ? .13 : 0;
        return (Math.min(t,1-t)-delay)/.28;
    }

    private void arm(Offset pose,double t,boolean left,double x,double y,double z,double elbow,double bend) {
        String side=left?"Left":"Right";
        int mirror=left?-1:1;
        double phase=raise(t,left), lift=ease(phase), curl=ease((phase-.16)/.84);
        pose.rotate(side+"Arm",x*lift,y*lift*mirror,z*lift*mirror);
        pose.rotate(side+"ForeArm",elbow*curl,0,bend*curl*mirror);
    }
    public void sample(double t,Offset pose) {
        if(!(t>0 && t<1)) return;
        double phase=Math.min(t,1-t)*4, fade=ease(phase);
        double turn=t*Math.PI*2, swing=Math.sin(turn*3)*fade;
        switch(this) {
            case PAT,STROKE -> {
                boolean low=this==STROKE;
                arm(pose,t,false,low?64:102,12,8,low?21:18+6*Math.cos(3*turn),-7+6*Math.sin(3*turn));
                pose.rotate("UpBody",(low?-27:-6)*fade,0,0);
                pose.rotate("Head",(low?-12:-4)*fade,0,4*fade);
            }
            case POINT -> {
                arm(pose,t,false,82,10,8,11,0);
                pose.rotate("UpperBody",0,5*fade,0);
            }
            case OFFER,ACCEPT,PRESENT -> {
                boolean two=this!=OFFER;
                double reach=this==ACCEPT?34:48;
                arm(pose,t,false,reach,two?7:12,9,48+4*Math.sin(turn),-9);
                if(two)arm(pose,t,true,reach,7,9,48+4*Math.sin(turn),-9);
                pose.rotate("UpBody",(this==PRESENT?-13:-6)*fade,0,0);
                pose.rotate("Head",-5*fade,0,0);
            }
            case BECKON -> {
                // Lift out to the side, hold the elbow, then trace two arcs in the frontal plane.
                double edge=Math.min(t,1-t),lift=ease(edge/.21),bend=ease((edge-.055)/.18);
                double beat=4*Math.PI*Math.clamp((t-.225)/.55,0,1),pulse=ease((edge-.195)/.09);
                double arc=Math.sin(beat)*pulse;
                pose.rotate("RightArm",13*lift,0,94*lift+2*arc);
                pose.rotate("RightForeArm",11*bend,0,74*bend+24*arc);
                pose.rotate("RightHand",-5*bend,8*bend,10*Math.sin(beat-.52)*pulse);
                pose.rotate("UpBody",-3*fade,4*fade,(-3+1.3*Math.sin(turn*2))*fade);
                pose.rotate("Head",2*fade,-3*fade,-4*fade);
            }
            case WAG -> {
                pose.rotate("UpBody",-3*fade,5*Math.sin(turn*2)*fade,2*swing);
                pose.rotate("Head",2*fade,-5*Math.sin(turn*2)*fade,-6*fade);
            }
            case CURTSY -> {
                double dip=FullBodyPose.curtsey(t-.018),open=FullBodyPose.sleeves(t);
                double nod=FullBodyPose.phrase(t,.253,.542,.601,.865);
                pose.rotate("UpBody",-14*dip,0,1.6*open);
                pose.rotate("Head",-11*nod,-3*open,2*nod);
                for(int sign:new int[]{-1,1}){
                    String side=sign>0?"Right":"Left";
                    double cuff=FullBodyPose.phrase(t,.092,.38,.735,1);
                    pose.rotate(side+"Arm",9*open,0,sign*(32*open+10*dip)+2*open);
                    pose.rotate(side+"ForeArm",12*cuff,0,-sign*(12*cuff+4*nod));
                }
            }
            case NO -> {
                pose.rotate("Head",-3*fade,20*Math.sin(2*turn)*fade,2*swing);
                pose.rotate("UpperBody",0,3*Math.sin(2*turn)*fade,0);
            }
            case WIPE -> {
                double sweep=ease((t-.29)/.4);
                arm(pose,t,false,50,0,140,8,84-19*sweep);
                pose.rotate("Head",-3*fade,0,(3-6*sweep)*fade);
                pose.rotate("UpperBody",-5*fade,0,0);
            }
            case YAWN -> {
                double breath=Math.pow(Math.sin(Math.PI*t),4);
                arm(pose,t,false,90,30,130,-4,112);
                pose.rotate("UpperBody",6*breath,0,0);
                pose.rotate("Head",9*breath-4*fade,0,-4*fade);
            }
            case HIPS -> {
                arm(pose,t,false,0,-10,55,6,-84);
                arm(pose,t,true,0,-10,55,6,-84);
                pose.rotate("UpBody",0,5*fade,-4*fade);
                pose.rotate("Head",3*fade,0,3*fade);
            }
            case FOLD -> {
                arm(pose,t,false,43,-10,10,23,-119);
                arm(pose,t,true,32,0,20,26,-95);
                pose.rotate("UpperBody",-3*fade,0,1.5*swing);
                pose.rotate("Head",-7*fade,0,4*fade);
            }
            case THINK -> {
                arm(pose,t,false,58,64,100,21,137);
                pose.rotate("Head",-5*fade,5*Math.sin(turn)*fade,-7*fade);
                pose.rotate("UpperBody",-4*fade,0,0);
            }
            case NOD -> pose.rotate("Head",-9*(1-Math.cos(turn*2))*fade,0,0);
            case TILT -> pose.rotate("Head",-4*fade,6*fade,15*fade);
            case WAVE -> {
                pose.rotate("RightArm",12*fade,0,106*fade);
                // Elbow out first, then sweep the forearm with the hand beside the temple.
                pose.rotate("RightForeArm",6*fade,0,(65+14*Math.sin(4*turn))*ease((phase-.28)/.72));
                pose.rotate("Head",0,0,-6*fade);
            }
            case SHELTER -> {
                pose.rotate("RightArm",24*fade,0,144*fade);
                pose.rotate("RightForeArm",1*fade,0,49*ease((phase-.32)/.68));
                pose.rotate("Head",-8*fade,0,-6*fade);
            }
            case CHILL -> {
                for(int sign:new int[]{-1,1}) {
                    String side=sign<0?"Left":"Right";
                    pose.rotate(side+"Arm",32*fade,0,-sign*9*fade);
                    pose.rotate(side+"ForeArm",54*fade+sign*6*swing,0,-sign*25*fade);
                }
                pose.rotate("Head",-10*fade,0,2*swing);
            }
            case SHAKE -> {
                pose.rotate("UpperBody",-5*fade,10*swing,0);
                pose.rotate("Head",-6*fade,-13*swing,5*swing);
                pose.rotate("LeftArm",0,0,-16*fade+5*swing);
                pose.rotate("RightArm",0,0,16*fade+5*swing);
            }
            case STRETCH -> {
                for(int side=-1;side<=1;side+=2) {
                    String arm=side<0?"Left":"Right";
                    pose.rotate(arm+"Arm",8*fade,0,side*141*fade);
                    pose.rotate(arm+"ForeArm",0,0,side*23*ease((phase-.25)/.75));
                }
                pose.rotate("UpperBody",6*fade,0,3*Math.sin(turn)*fade);
            }
            case BOW -> {
                double bow=ease(Math.min(t/.36,(1-t)/.38));
                pose.rotate("UpBody",-32*bow,0,0);
                pose.rotate("UpperBody",-16*bow,0,0);
                pose.rotate("Head",-12*bow,0,0);
                pose.rotate("LeftArm",28*bow,0,0);
                pose.rotate("RightArm",28*bow,0,0);
            }
        }
    }
}
