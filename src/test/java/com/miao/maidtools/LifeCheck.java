package com.miao.maidtools;

public class LifeCheck {
    public static void main(String[] args){
        LifeSense s=new LifeSense();
        for(int i=0;i<=150;i++)if(s.step(i*5,"ice",0,64,0))throw new AssertionError("idle");
        for(int i=1;i<=120;i++)if(s.step(750+i*5,"ice",i*.6,64,0)!=(i==120))throw new AssertionError("walk "+i);
        for(int i=0;i<300;i++)if(s.step(1360+i*5,i%2==0?"ice":"grass",80+i*.8,64,0))throw new AssertionError("mixed terrain");
        for(int i=0;i<200;i++)if(s.step(3000+i*5,"sand",i*8,64,0))throw new AssertionError("teleport");
        for(int i=0;i<12;i++)if(s.work(100*i,"挖掘")!=(i==11))throw new AssertionError("work");
        for(int i=0;i<50;i++)if(s.work(1800+i*100,i%2==0?"烧炼":"采集"))throw new AssertionError("switch");
        if(!LifeSense.front(1,1,0,1)||LifeSense.front(0,-1,0,1)||LifeSense.front(1,0,0,1)||LifeSense.front(0,4,0,1))throw new AssertionError("front");
        System.out.println("terrain, work and facing checks passed");
    }
}
