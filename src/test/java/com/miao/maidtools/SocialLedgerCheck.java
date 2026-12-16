package com.miao.maidtools;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import static com.miao.maidtools.SocialLedger.*;
import static com.miao.maidtools.PairProgress.Event.*;
public class SocialLedgerCheck {
    public static void main(String[] args){
        var pair=new CompoundTag();UUID a=UUID.randomUUID(),b=UUID.randomUUID();pair.putInt("points",91);
        if(!view(pair,a,b).isEmpty())throw new AssertionError("invented past");
        apply(pair,a,b,MEAL,10);apply(pair,a,b,MEAL,20);
        var x=view(pair,a,b);var y=view(pair,b,a);
        if(x.getInt("关怀")!=2 || y.getInt("信任")!=2 || !wishes(y,100) || wishes(x,100))throw new AssertionError("direction");
        apply(pair,b,a,MEAL,24010);if(wishes(x,24010)||wishes(y,24010))throw new AssertionError("reciprocity loop");
        int prior=desire(x,24010);friction(pair,a,b,24010);friction(pair,a,b,24011);
        if(desire(x,24011)>=prior || y.getInt("介意")!=0 || x.getInt("介意")!=6)throw new AssertionError("friction");
        friction(pair,a,b,26411);if(x.getInt("信任")!=1)throw new AssertionError("repeated");
        if(!describe(x,100000).contains("介意0"))throw new AssertionError("decay");
        System.out.println("Social ledger: legacy, asymmetric care, cooldown, return, friction and recovery passed");
    }
}
