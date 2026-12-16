package com.miao.maidtools;

import java.util.regex.Pattern;

/** Whole-sentence grammar. Never reinterpret an explicit material name as a pointer. */
record PointIntent(Kind kind, Source source, int count, boolean confirm, boolean intact) {
    enum Kind { IDENTIFY, RECIPE, GATHER, YES, NO, BIND, MARK, RECALL }
    enum Source { LOOK, HAND, AUTO, LAST }
    private static final String OBJECT="(刚才那个|刚刚那个|上一个|我手里的这个|我手上这个|手里的这个|手上这个|手里的|我手里的|我指的这个|这个方块|这块|这个|这种东西|这种|这些)";
    private static final String AMOUNT="(半组|一组|一点|点|一些|几个|[零一二两三四五六七八九十百0-9]+[个块组]?)?";
    private static final Pattern GATHER=Pattern.compile("(?:再)?(采集|挖掘|挖|采|收集|找|踩)"+AMOUNT+OBJECT);
    private static final Pattern MORE=Pattern.compile("(?:刚才那个|刚刚那个|上一个)(?:再)?(?:来|要|采集|挖|采|收集)"+AMOUNT);
    private static final Pattern QUERY=Pattern.compile(OBJECT+"(是什么东西|是什么|是啥|叫什么名字|叫什么|怎么合成|怎么制作|怎么做|如何合成|能做吗|的配方)");

    static PointIntent parse(String raw) {
        if(raw.length()>100) return null;
        String s=raw.replaceAll("[\\s　，,、]","").replaceFirst("[。！!？?]+$","")
                .replaceFirst("^(?:请|麻烦)?(?:你)?(?:给我|帮我|替我)?(?:去)?","").replaceFirst("(?:吧|呢|呀|啊)$","");
        Kind simple=switch(s) {
            case "确认采集","确认挖掘","对就是这个","就采这个" -> Kind.YES;
            case "取消这次采集确认","取消采集确认","不是这个","不采这个" -> Kind.NO;
            case "以后东西放这里","以后东西就放这里","以后放这里","绑定这个箱子","把这个箱子设为成品箱","以后放这个箱子里" -> Kind.BIND;
            case "记住这里","记住这个地方","记一下这里","标记这里" -> Kind.MARK;
            case "这是什么","这是啥","这是什么东西" -> Kind.IDENTIFY;
            case "上次标记的位置","刚才记的地方在哪","上次记的地方在哪","标记点在哪" -> Kind.RECALL;
            default -> null;
        };
        if(simple!=null) return new PointIntent(simple,simple==Kind.IDENTIFY?Source.AUTO:Source.LOOK,0,false,false);
        var query=QUERY.matcher(s);
        if(query.matches()) {
            boolean identify=query.group(2).matches("是.*|叫.*");
            return new PointIntent(identify?Kind.IDENTIFY:Kind.RECIPE,source(query.group(1)),1,false,false);
        }
        boolean intact=s.endsWith("要完整的")||s.endsWith("要原块");
        if(intact) s=s.replaceFirst("(?:要完整的|要原块)$","");
        var more=MORE.matcher(s);
        if(more.matches()) return new PointIntent(Kind.GATHER,Source.LAST,amount(more.group(1)),false,intact);
        var gather=GATHER.matcher(s);
        if(!gather.matches()) return null;
        boolean typo=gather.group(1).equals("踩");
        if(typo && !"点".equals(gather.group(2)) && !"一点".equals(gather.group(2))) return null;
        return new PointIntent(Kind.GATHER,source(gather.group(3)),amount(gather.group(2)),typo,intact);
    }

    private static Source source(String noun) {
        if(noun.startsWith("刚")||noun.equals("上一个")) return Source.LAST;
        if(noun.contains("手")) return Source.HAND;
        return noun.equals("这个")||noun.startsWith("这种") ? Source.AUTO : Source.LOOK;
    }

    static int amount(String raw) {
        if(raw==null) return 1;
        if(raw.matches("一点|点|一些|几个")) return 8;
        if(raw.equals("半组")) return 32;
        String n=raw.replaceFirst("[个块组]$","").replace('两','二');
        int value=0;
        if(n.matches("[0-9]{1,4}")) value=Integer.parseInt(n);
        else if(n.matches("(?:[一二]百零?)?(?:[一二三四五六七八九]?十)?[一二三四五六七八九]?")) {
            int digit=0;
            for(char c:n.toCharArray()) {
                if(c=='百'||c=='十'){ value+=(digit==0?1:digit)*(c=='百'?100:10); digit=0; }
                else digit="零一二三四五六七八九".indexOf(c);
            }
            value+=digit;
        }
        return raw.endsWith("组") ? value*64 : value;
    }
}
