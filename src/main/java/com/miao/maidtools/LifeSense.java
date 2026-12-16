package com.miao.maidtools;

/** Evidence for repeated work and terrain; elapsed time alone never counts as activity. */
final class LifeSense {
    private String job,ground;
    private long firstWork,lastWork,lastSample=-1,walking,lastStep;
    private int units;
    private double distance,x,y,z;
    boolean work(long now,String kind){
        if(kind==null || !kind.equals(job) || now-lastWork>400 || now<lastWork){job=kind;units=0;firstWork=now;}
        lastWork=now;
        if(kind!=null && ++units>=12 && now-firstWork>=900){units=0;firstWork=now;return true;}
        return false;
    }
    boolean step(long now,String block,double px,double py,double pz){
        double dx=px-x,dz=pz-z,ds=Math.sqrt(dx*dx+dz*dz);
        long dt=now-lastSample;
        if(block==null || !block.equals(ground) || lastSample<0 || dt>15 || dt<=0 || ds>5 || Math.abs(py-y)>2 || now-lastStep>60){
            ground=block;walking=0;distance=0;lastStep=now;
        } else if(ds>.15){distance+=ds;walking+=dt;lastStep=now;}
        lastSample=now;x=px;y=py;z=pz;
        if(walking<600 || distance<60)return false;
        walking=0;distance=0;return true;
    }
    static boolean front(double dx,double dz,double lookX,double lookZ){
        double len=Math.hypot(dx,dz);
        return len>=.82 && len<=2.35 && (dx*lookX+dz*lookZ)/len>=.58;
    }
}
