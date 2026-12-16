package com.miao.maidtools;

import java.util.regex.Pattern;

/** Only complete utterances qualify. Short replies require a live conversational reference. */
enum GuideIntent {
    NONE, START, DISTANCE, PAUSE, RESUME, STOP;

    private static final Pattern REQUEST = Pattern.compile("(?:那就?|好[的啊呀吧哇嘞]?|行啊?|可以啊?|嗯+)?(?:请|麻烦)?你?快?"
            + "(?:(?:给|帮|为)(?:我|我们|咱们?)带个?路|带个?路|(?:带|领)(?:我|我们|咱们?)(?:(?:过去|去|到)"
            + "(?:那里|那边|那儿|这边|那[个座栋]?(?:建筑物?|房子|屋子|地方|塔|遗迹|村子|村庄)(?:那里|那边|那儿)?)?"
            + "(?:看看|瞧瞧|看一下|看一看|看一眼)?|看看|瞧瞧|看一下|看一看|看一眼))(?:吧|呗|啊|呀|嘛|好吗|好不好|可以吗|行吗)?");
    private static final Pattern ACCEPT = Pattern.compile("(?:那就?|好[的啊呀吧哇嘞]?|行啊?|可以啊?|嗯+)?(?:我们|咱们?|我)?(?:也?想|要)?(?:一起)?"
            + "(?:(?:过去|去|走)(?:那里|那边|那儿|这边|那[个座栋]?(?:建筑物?|房子|屋子|地方|塔|遗迹|村子|村庄))?(?:看看|瞧瞧|看一下|看一看|看一眼|逛逛|转转)?|看看去?|瞧瞧去?)(?:吧|呗|啊|呀|嘛|好吗|好不好|可以吗|行吗)?");

    static GuideIntent parse(String raw, boolean fresh, boolean guiding) {
        String text=raw.replaceAll("[\\s　，,、~～…]", "").replaceFirst("[。！!？?]+$", "");
        if (REQUEST.matcher(text).matches()) return START;
        if (text.matches("停止带路|不用带路了?|取消带路")) return STOP;
        if (!fresh && !guiding) return NONE;
        if (text.matches("(?:我|我们)?(?:先)?不(?:去|过去)(?:了)?|算了不去了")) return STOP;
        if (text.matches("(?:那边|那里|那儿|那[个座栋]?(?:建筑物?|房子)|目的地)?(?:离我(?:们)?|离这里|离这儿)?(?:还)?(?:有多远|多远|远不远|远吗|有多远啊|有多少格|差多少格|剩多少格|在哪儿?|在哪里|在哪边|哪个方向)(?:呢|呀|啊)?")) return DISTANCE;
        if (guiding && text.matches("(?:你)?(?:先)?(?:等一下|等等|等等我|等我一下|等我|停一下|暂停带路|暂停一下)(?:吧|啊)?(?:我整理一下背包)?")) return PAUSE;
        if (guiding && text.matches("继续带路吧?|继续走吧?|接着走吧?|继续吧?|跟上了|我准备好了")) return RESUME;
        if (ACCEPT.matcher(text).matches()) return guiding ? RESUME : START;
        return NONE;
    }
}
