package com.miao.maidtools;

public class CompanionCheck {
    public static void main(String[] args) {
        for(String bad:new String[]{null,"","一句","甲|乙|丙","你好|你好"," /give @s |好的","甲|---取消挖掘","甲|乙\n指令","甲|https://example.org","a".repeat(50)+"|好"})
            if(CompanionLines.parse(bad)!=null)throw new AssertionError(bad);
        if(!CompanionLines.parse("  今天去哪？｜一起去看花吧。 ")[1].equals("一起去看花吧。"))throw new AssertionError();
        if(!CompanionLines.subject("昨天主人在秘密基地的矿井挖矿，坐标 1 2 3").equals("采矿"))throw new AssertionError();
        if(!CompanionLines.subject("/tp @s 10 10 10").isEmpty() || !CompanionLines.subject("密码是12345").isEmpty())throw new AssertionError();
        if(!CompanionLines.unhappy("主人，我今天有点难过。") || CompanionLines.unhappy("主人，别难过！") || CompanionLines.unhappy("我没有不开心"))throw new AssertionError();
        if(WaterScore.rank(false,5,5,0)>=WaterScore.rank(false,5,-5,0))throw new AssertionError("wrong bank");
        if(WaterScore.rank(false,6,3,1)>=WaterScore.rank(false,6,3,-1))throw new AssertionError("upstream");
        if(WaterScore.rank(true,8,8,0)>=WaterScore.rank(true,8,2,0))throw new AssertionError("side drift");
        if(WaterScore.rank(false,6,6,-1)>=WaterScore.rank(true,8,8,1))throw new AssertionError("missed dry exit");
        System.out.println("Dialogue parsing, topic minimization, mood and shore scoring passed");
    }
}
