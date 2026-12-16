package com.miao.maidtools;

public class ExpressionCheck {
    public static void main(String[] args){
        if(MaidExpression.request("向我招招手吧").motion()!=MaidMotion.BECKON
                || MaidExpression.request("摇摇尾巴").motion()!=MaidMotion.WAG
                || MaidExpression.request("行个屈膝礼").motion()!=MaidMotion.CURTSY)throw new AssertionError("gesture intent");
        for(var motion:MaidMotion.values()) {
            var face=MaidExpression.forMotion(motion);
            if((motion.name()+":"+face.name()).length()>32) throw new AssertionError(motion);
        }
        for(var face:MaidExpression.values()) {
            for(int i=0;i<=100;i++) {
                double t=i/100d, w=MaidExpression.weight(t);
                if(w<0 || w>1 || (i==0 || i==100) && w!=0) throw new AssertionError(t);
                for(boolean right:new boolean[]{false,true}) {
                    var eye=face.eye(t,right,1,0,0);
                    if(!(eye.scale()>=0 && eye.scale()<1.2) || Math.abs(face.earRoll(right,t))>.4)
                        throw new AssertionError(face);
                    // Inner corner and midpoint must meet the upper edge throughout the transition.
                    for(double x:new double[]{0,.6,1.4}) {
                        double edge=34.55+eye.browY()+(right?-x:x)*Math.sin(eye.roll());
                        double gap=edge-(33.2+1.5*eye.scale());
                        if(face==MaidExpression.JOY && eye.scale()<.041){
                            if(gap>.60 || gap<-.37)throw new AssertionError("smile height");
                        } else if(gap>.065 || gap<-.37)throw new AssertionError(face+" gap="+gap+" t="+t);
                    }
                    var blink=face.eye(t,right,0,-1.4,0);
                    if(blink.scale()!=0 || Math.abs(blink.browY()+1.4)>(face==MaidExpression.JOY?.61:.13))throw new AssertionError("double eyelid offset");
                    if((i==0||i==100) && !face.eye(t,right,.7,-.42,.12).equals(new MaidExpression.Eye(.7,-.42,.12)))throw new AssertionError("pose leak");
                }
            }
        }
        var wink=MaidExpression.WINK.eye(.5,true,1,0,0);
        if(wink.scale()!=0 || wink.browY()>-1.35 || MaidExpression.WINK.eye(.5,false,1,0,0).browY()!=0)throw new AssertionError("wink");
        for(var f:new MaidExpression[]{MaidExpression.JOY,MaidExpression.SLEEPY,MaidExpression.RELIEF})
            for(boolean right:new boolean[]{false,true})if(f.eye(.5,right,1,0,0).scale()!=0)throw new AssertionError("squashed pupil");
        var puzzled=MaidExpression.PUZZLED;
        if(MaidExpression.JOY.eye(.5,true,1,0,0).browY() < -.85)throw new AssertionError("low smile");
        if(puzzled.browRoll(true)*puzzled.browRoll(false)>=0 || MaidExpression.questionTilt(.5)<.22 || Math.abs(MaidExpression.questionTilt(.1))>1e-8)throw new AssertionError("question pose");
        check("主人，是这个吗？我没太听懂。",MaidMotion.TILT);
        if(MaidExpression.request("笑一个！").face()!=MaidExpression.JOY || MaidExpression.request("跟我挥挥手吧").motion()!=MaidMotion.WAVE
                || MaidExpression.request("请你眨眨眼好吗？").face()!=MaidExpression.WINK)throw new AssertionError("gesture request");
        for(String s:new String[]{"不要笑一个","她刚才挥挥手","先别眨眨眼","帮我挖八块石头","你为什么不笑一个"})
            if(MaidExpression.request(s)!=null)throw new AssertionError(s);
        if(puzzled.eye(.5,true,1,0,0).browY()-puzzled.eye(.5,false,1,0,0).browY()<.5)throw new AssertionError("weak asymmetry");
        check("主人，欢迎回来！",MaidMotion.WAVE);
        check("不好意思，我没听懂。",MaidMotion.TILT);
        check("好的，不过缺少木板。",MaidMotion.NO);
        check("不用谢，主人。",MaidMotion.BOW);
        check("好困呀，晚安。",MaidMotion.YAWN);
        check("收到。",MaidMotion.NOD);
        if(MaidExpression.reply("箱子坐标 3,4,5")!=null || MaidExpression.reply(null)!=null)throw new AssertionError("neutral");
        System.out.println("Expressions, cue selection, packet bounds and fade checks OK");
    }
    static void check(String s,MaidMotion m){if(MaidExpression.reply(s).motion()!=m)throw new AssertionError(s);}
}
