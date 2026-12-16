package com.miao.maidtools;

import java.util.regex.Pattern;

record DigIntent(Action action, String member, int total, boolean contextual) {
    enum Action { PAUSE, RESUME, CHANGE, JOIN, LEAVE, STATUS, LAST, END }
    private static final Pattern CHANGE=Pattern.compile("(?:把)?(挖掘|挖矿|采矿)?(?:目标|总数|数量)?(?:改成|改为|改到|只要|只挖)(半组|[0-9零一二两三四五六七八九十百]+[组块个]?)(?:就够了|就行了?|就好|够了)?");
    private static final Pattern JOIN=Pattern.compile("(?:让|叫)?([\\p{L}0-9_]{1,24}?)(?:也)?(?:来帮忙挖矿|来帮忙挖|来帮忙|来一起挖|一起挖|加入挖掘|加入采矿)");
    private static final Pattern LEAVE=Pattern.compile("(?:让|叫)?([\\p{L}0-9_]{1,24}?)(?:先回来|退出挖掘|退出协作挖掘|先别挖了)(?:你继续挖|其他人继续挖)?");
    static DigIntent parse(String raw) {
        if(raw.length()>96) return null;
        String s=raw.replaceAll("[\\s　，,、]","").replaceFirst("[。！!？?]+$","").replaceFirst("^(?:请|麻烦)?(?:帮我|给我)?","").replaceFirst("吧$","");
        Action a=switch(s) {
            case "暂停挖掘","暂停挖矿","先暂停挖掘","暂停采矿","你们先停一下","等一下","先停一下","暂停一下" -> Action.PAUSE;
            case "继续挖掘","继续挖矿","继续挖","接着挖","恢复挖掘","继续刚才的挖掘","继续","可以继续了" -> Action.RESUME;
            case "挖掘进度","采矿进度","挖了多少","还要挖多少","你们挖了多少","每个人挖了多少","各自挖了多少","全队挖掘进度" -> Action.STATUS;
            case "上次挖了多少","刚才挖了多少","上一单挖了多少","上次挖掘记录","挖掘记录" -> Action.LAST;
            case "结束这次挖掘","结束挖掘","全队停止挖掘","取消这次挖掘" -> Action.END;
            default -> null;
        };
        if(a!=null) return new DigIntent(a,"",0,s.matches("等一下|先停一下|暂停一下|继续|可以继续了|继续挖|继续挖矿|接着挖"));
        var amount=CHANGE.matcher(s);
        if(amount.matches()) return new DigIntent(Action.CHANGE,"",PointIntent.amount(amount.group(2)),amount.group(1)==null&&!s.contains("挖"));
        if(s.matches("(?:不要|别|不用|不让|你们|我们|大家|一起|帮我|不许|禁止).*")) return null;
        var join=JOIN.matcher(s);
        if(join.matches()) return new DigIntent(Action.JOIN,join.group(1),0,true);
        var leave=LEAVE.matcher(s);
        if(leave.matches()) return new DigIntent(Action.LEAVE,leave.group(1),0,true);
        return null;
    }
}
