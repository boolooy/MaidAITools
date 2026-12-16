package com.miao.maidtools;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;

/** Server-thread counters. No prompt, response or player name is retained. */
final class HouseholdBudget {
    private static final Map<ServerPlayer,HouseholdBudget> stats=new WeakHashMap<>();
    private long next;private int daily,life,pair,decisions,local,failed;
    static HouseholdBudget of(ServerPlayer p){return stats.computeIfAbsent(p,k->new HouseholdBudget());}
    static void reset(){stats.clear();}
    boolean ready(int tick){return tick>=next;}
    void sent(int tick,String kind){
        next=tick+20L*MaidConfig.LIFE_AI_SECONDS.get();
        switch(kind){case "反思"->daily++;case "同伴"->pair++;default->life++;}
    }
    void decision(){decisions++;}
    void local(){local++;}
    void fallback(){failed++;}
    String report(){return "本次登录：空闲评估 "+decisions+"，空闲直接执行 "+local+"；模型请求：生活 "+life+"、双人 "+pair+"、反思 "+daily+"；无效或失败回退 "+failed+"。不含普通聊天、同行事件和生产规划。";}
}
