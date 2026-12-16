package com.miao.maidtools;

/** Sagittal two-link reach. Distances are blocks, angles are local degrees, measured from arm down. */
public record ContactPose(double shoulder,double elbow,double lean) {
    private static final double UPPER=5.51*.65/16, LOWER=7.31*.65/16;
    public static ContactPose solve(double forward,double height,boolean pat){
        double lean=Math.clamp((1.14-height)*35+(forward-.48)*32,0,pat?36:17);
        double x=Math.max(.10,forward-.38*Math.sin(Math.toRadians(lean)));
        double y=height-(.80+.38*Math.cos(Math.toRadians(lean)));
        double length=Math.clamp(Math.hypot(x,y),.25,UPPER+LOWER-.005);
        double elbow=Math.acos(Math.clamp((length*length-UPPER*UPPER-LOWER*LOWER)/(2*UPPER*LOWER),-1,1));
        double shoulder=Math.atan2(x,-y)-Math.atan2(LOWER*Math.sin(elbow),UPPER+LOWER*Math.cos(elbow));
        return new ContactPose(Math.clamp(Math.toDegrees(shoulder)+lean,12,142),Math.toDegrees(elbow),lean);
    }

    public void sample(MaidMotion action,double t,MaidMotion.Offset out){
        double lift=action.armBlend(t,"RightArm");
        double beat=Math.sin(t*6*Math.PI);
        boolean touch=action==MaidMotion.PAT || action==MaidMotion.STROKE;
        boolean two=action==MaidMotion.PRESENT || action==MaidMotion.ACCEPT;
        out.rotate("UpBody",-lean*lift,0,0);
        out.rotate("Head",(touch?-6:-3)*lift,0,(touch?4:0)*lift);
        for(int sign=1;sign>=(two?-1:1);sign-=2){
            String side=sign==1?"Right":"Left";
            out.rotate(side+"Arm",shoulder*lift,(two?5:12)*sign*lift,5*sign*lift);
            out.rotate(side+"ForeArm",(elbow+(touch?6*beat:0))*lift,(touch?4*beat:0)*lift,-sign*6*lift);
        }
    }
}
