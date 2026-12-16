package com.miao.maidtools;

/** Face channels for the installed rig, independent of arm poses. */
public enum MaidExpression {
    SMILE("微笑","weixiao",.82,  3,  4),
    JOY("开心","xiao",0, 0, 13),
    WINK("眨眼","weixiao",1,  0, 10),
    SURPRISE("惊讶","jingya",1.08,  1, 16),
    WORRIED("担心","kongju",.79,-11,-17),
    SLEEPY("困倦","jingya",0, -2,-15),
    CURIOUS("好奇","jingya",.96,  6,  9),
    SHY("害羞","weixiao",.62, -6,-12),
    FOCUS("认真","weixiao",.78, 11, -3),
    PROUD("得意","xiao",.7,  9,  8),
    PUZZLED("疑惑","jingya",1, -12,  3),
    RELIEF("放松","weixiao",0, -2, -7);

    public final String label,mouth;
    private final double lid,tilt,ear;
    MaidExpression(String label,String mouth,double lid,double tilt,double ear){
        this.label=label;this.mouth=mouth;this.lid=lid;this.tilt=tilt;this.ear=ear;
    }
    public static final java.util.List<String> COMMANDS=java.util.stream.Stream.concat(
            java.util.Arrays.stream(values()).map(e->e.label),java.util.stream.Stream.of("停止")).toList();

    public static MaidExpression forMotion(MaidMotion m){
        return switch(m){
            case PAT,STROKE,ACCEPT -> RELIEF;
            case POINT -> FOCUS;
            case OFFER,PRESENT,BECKON,CURTSY -> SMILE;
            case WAG -> JOY;
            case NOD -> SMILE; case TILT -> CURIOUS; case WAVE -> JOY; case SHELTER,CHILL -> WORRIED;
            case SHAKE,STRETCH -> RELIEF; case BOW -> SHY; case WIPE -> RELIEF; case YAWN -> SLEEPY;
            case HIPS -> PROUD; case NO,FOLD -> FOCUS; case THINK -> PUZZLED;
        };
    }
    public static double weight(double t){
        double u=Math.clamp(Math.min(t,1-t)*6,0,1);
        return u*u*(3-2*u);
    }
    private static double close(double t,double halfHold,double ramp){
        double u=Math.clamp((Math.abs(t-.5)-halfHold)/ramp,0,1);
        return u*u*(3-2*u);
    }
    public double openness(double t,boolean right){
        if(this==WINK && right) return close(t,.105,.105);
        if(this==SLEEPY) return .66*close(t,.215,.2);
        if(this==RELIEF) return .84*close(t,.14,.18);
        if(this==PUZZLED) return right?1.16:.50+.10*close(t,.1,.25);
        if(this==CURIOUS) return right?1.04:.86;
        return lid;
    }
    public double browRoll(boolean right){
        double degrees=this==PUZZLED && !right?-3:tilt;
        return Math.toRadians((right?1:-1)*degrees);
    }
    // On this rig the dark brow doubles as the closed eye. Anchor its lower edge
    // to the moving top of the lid. Tilt around the contact area, not the outer pivot.
    public record Eye(double scale,double browY,double roll) {}
    public Eye eye(double t,boolean right,double baseScale,double baseY,double baseRoll){
        double w=weight(t), open=openness(t,right);
        double scale=baseScale*(1-w+w*open);
        double roll=browRoll(right)*w;
        double drop=1.4*(scale-baseScale);
        double pivotCorrection=(right?1:-1)*.55*Math.sin(roll);
        // Lift only once the eye has closed; never separate the brow from an open eye.
        double lift=this==JOY?.60*joyArch(t):0;
        return new Eye(scale,baseY+drop+pivotCorrection+lift,baseRoll+roll);
    }
    public static double joyArch(double t){
        double u=Math.clamp((weight(t)-.96)/.04,0,1);
        return u*u*(3-2*u);
    }
    public static double questionTilt(double t){return Math.toRadians(14)*weight(t)*(1-close(t,.19,.19));}
    public double earRoll(boolean right,double t){
        if(this==PUZZLED) return Math.toRadians((right?15:11)+4*Math.sin(4*Math.PI*t));
        return Math.toRadians((right?1:-1)*(ear+3*Math.sin(4*Math.PI*t)));
    }

    public record Cue(MaidMotion motion,MaidExpression face) {}
    /** Explicit requests only. Do not interpret an observation or a negative sentence as a command. */
    public static Cue request(String raw){
        if(raw==null || raw.length()>48) return null;
        String s=raw.replaceAll("[\\s　，,、]","").replaceFirst("[。！!？?~～]+$","")
                .replaceFirst("^(?:请|麻烦)?你?(?:给我|对我|跟我|向我|帮我)?","")
                .replaceFirst("(?:给我看|让我看看)?(?:吧|呀|好吗|好不好|可以吗)?$","");
        return switch(s){
            case "笑一个","笑一笑","笑一下","开心地笑一个" -> new Cue(null,JOY);
            case "微笑一下","微笑一个" -> new Cue(null,SMILE);
            case "眨眨眼","眨个眼","眨一下眼睛" -> new Cue(null,WINK);
            case "挥挥手","挥个手","挥手打个招呼" -> new Cue(MaidMotion.WAVE,JOY);
            case "招手","招招手","招个手","招一下手","招手打个招呼" -> new Cue(MaidMotion.BECKON,SMILE);
            case "摇尾巴","摇摇尾巴","摇一下尾巴","摆摆尾巴" -> new Cue(MaidMotion.WAG,JOY);
            case "屈膝礼","行个屈膝礼","做个屈膝礼" -> new Cue(MaidMotion.CURTSY,SMILE);
            case "点点头","点个头" -> new Cue(MaidMotion.NOD,SMILE);
            case "摇摇头","摇个头" -> new Cue(MaidMotion.NO,FOCUS);
            case "歪歪头","歪个头","摆个疑惑的表情" -> new Cue(MaidMotion.TILT,PUZZLED);
            case "鞠个躬","鞠一躬" -> new Cue(MaidMotion.BOW,SHY);
            case "伸个懒腰","伸伸懒腰" -> new Cue(MaidMotion.STRETCH,RELIEF);
            default -> null;
        };
    }
    public static Cue reply(String text){
        if(text==null || text.isBlank()) return null;
        if(text.matches("(?s).*(没听懂|没太听懂|不太明白|没听清|什么意思|指的是|哪一个|哪一位|你是说|您是说|再说一遍|能说清楚|没弄明白).*")) return new Cue(MaidMotion.TILT,PUZZLED);
        if(text.matches("(?s).*(做不到|无法完成|缺少|没有合适|对不起|抱歉|不行|办不到).*")) return new Cue(MaidMotion.NO,WORRIED);
        if(text.matches("(?s).*(吓了|好怕|害怕|小心|担心你).*")) return new Cue(MaidMotion.TILT,WORRIED);
        if(text.matches("(?s).*(没想到|竟然|居然|真的吗|哇！).*")) return new Cue(MaidMotion.TILT,SURPRISE);
        if(text.matches("(?s).*(不客气|不用谢|过奖|害羞|不好意思|谢谢主人).*")) return new Cue(MaidMotion.BOW,SHY);
        if(text.matches("(?s).*(早上好|你好呀|好久不见|欢迎回来|早安|晚上好).*")) return new Cue(MaidMotion.WAVE,JOY);
        if(text.matches("(?s).*(太好了|好开心|太棒了|嘻嘻|嘿嘿|好耶).*")) return new Cue(MaidMotion.NOD,JOY);
        if(text.matches("(?s).*(去休息|晚安|好困|想睡).*")) return new Cue(MaidMotion.YAWN,SLEEPY);
        if(text.matches("(?s).*(好的|明白了|知道了|没问题|好嘞|收到).*")) return new Cue(MaidMotion.NOD,SMILE);
        return null;
    }
}
