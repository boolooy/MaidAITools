package com.miao.maidtools;

public class ContactCheck {
    public static void main(String[] args){
        for(double x=.15;x<1.2;x+=.025)for(double y=.2;y<2.2;y+=.025){
            var pose=ContactPose.solve(x,y,true);
            if(!(pose.elbow()>=0 && pose.elbow()<=150 && pose.shoulder()>=12 && pose.shoulder()<=142 && pose.lean()<=36))throw new AssertionError(pose);
        }
        for(double[] goal:new double[][]{{.51,1.36},{.47,1.05},{.48,.85}}){
            var p=ContactPose.solve(goal[0],goal[1],true);
            double a=Math.toRadians(p.shoulder()-p.lean()),b=a+Math.toRadians(p.elbow());
            double x=.38*Math.sin(Math.toRadians(p.lean()))+.224*Math.sin(a)+.297*Math.sin(b);
            double y=.8+.38*Math.cos(Math.toRadians(p.lean()))-.224*Math.cos(a)-.297*Math.cos(b);
            if(Math.hypot(x-goal[0],y-goal[1])>.045)throw new AssertionError(p+" -> "+x+","+y);
        }
        System.out.println("Contact: joint bounds and three reachable reference heights passed");
    }
}
