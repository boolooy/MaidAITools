package com.miao.maidtools;

/** Only these broad categories may leave the owner's chat history. */
final class CompanionLines {
    static String subject(String line) {
        if(line==null || line.length()>256 || line.contains("http") || line.contains("@") || line.startsWith("/")) return "";
        if(line.matches("(?s).*(采矿|挖矿|铁矿|挖石头|矿洞|矿井).*"))return "采矿";
        if(line.matches("(?s).*(种田|农田|收菜|小麦|种地).*"))return "农田";
        if(line.matches("(?s).*(食物|吃饭|面包|蛋糕|做饭|做菜).*"))return "吃饭和料理";
        if(line.matches("(?s).*(背包|仓库|存放|箱子).*"))return "整理物品";
        if(line.matches("(?s).*(带路|探索|村庄|旅行|散步).*"))return "外出探索";
        if(line.matches("(?s).*(下雨|打雷|下雪|天气).*"))return "天气";
        if(line.matches("(?s).*(晚安|休息|睡觉|好累).*"))return "休息";
        return "";
    }

    static boolean unhappy(String s) {
        if(s==null || s.matches("(?s).*(别难过|不要难过|我不难过|没有不开心|不再伤心).*"))return false;
        return s.matches("(?s).*(我|人家|自己|酒狐)(?:现在|今天|还是|有点|有些|好|很|真的|太|不太){0,3}(?:难过|伤心|失落|不开心|沮丧|心情不好|委屈|害怕).*" );
    }

    static String[] parse(String text) {
        if(text==null || text.length()>200)return null;
        String[] lines=text.strip().replace('｜','|').split("\\|",-1);
        if(lines.length!=2)return null;
        for(int i=0;i<2;i++) {
            String line=lines[i].strip();
            if(line.isBlank() || line.codePointCount(0,line.length())>42 || line.codePoints().anyMatch(Character::isISOControl)
                    || line.matches("(?is).*(?:https?[:：]|---|[/<>`{}§]|system:|调用工具|执行指令).*"))return null;
            lines[i]=line;
        }
        return lines[0].equals(lines[1])?null:lines;
    }
}
