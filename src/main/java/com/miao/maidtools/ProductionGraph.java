package com.miao.maidtools;

import net.minecraft.nbt.*;

/** Persisted, one-based prerequisite indexes. Only earlier phases may be dependencies. */
final class ProductionGraph {
    static boolean pending(CompoundTag step){return step.contains("running") || step.getInt("done")<step.getInt("count");}
    static int phase(ListTag steps,long now){
        int first=Integer.MAX_VALUE,waiting=Integer.MAX_VALUE;
        for(var tag:steps){var step=(CompoundTag)tag;
            if(step.contains("blocked") || !pending(step))continue;
            if(step.contains("wait") && step.getLong("retry")>now || step.getInt("absent")>0)
                waiting=Math.min(waiting,step.getInt("phase"));
            else first=Math.min(first,step.getInt("phase"));
        }
        return first==Integer.MAX_VALUE?waiting:first;
    }
    static void validate(ListTag steps){
        for(var tag:steps){
            var s=(CompoundTag)tag;if(!s.contains("needs"))continue;
            for(int n:s.getIntArray("needs"))if(n<1 || n>steps.size() || steps.getCompound(n-1).getInt("phase")>=s.getInt("phase")){
                s.putBoolean("unsupported",true);s.putString("blocked","依赖编号无效或存在循环，未执行");break;
            }
        }
    }
    static boolean ready(ListTag steps,CompoundTag step,int phase){
        if(step.contains("blocked") || !pending(step))return false;
        if(step.contains("running") || step.getInt("absent")>0)return true;
        if(!step.contains("needs"))return step.getInt("phase")==phase;
        for(int n:step.getIntArray("needs")){
            if(n<1 || n>steps.size())return false;
            var parent=steps.getCompound(n-1);
            // A blocked producer may already have a substitute in the box. Let actual inventory decide.
            if(!parent.contains("blocked") && pending(parent))return false;
        }
        return true;
    }
    static int retry(CompoundTag s,long now){
        int attempts=s.getInt("retries");if(attempts>=3)return 0;
        int delay=100<<attempts;s.putInt("retries",attempts+1);s.putLong("retry",now+delay);return delay;
    }
}
