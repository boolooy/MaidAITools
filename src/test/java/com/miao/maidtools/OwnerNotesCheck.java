package com.miao.maidtools;
import net.minecraft.nbt.CompoundTag;
import static com.miao.maidtools.OwnerNotes.*;
import static com.miao.maidtools.FurnaceChoice.FURNACE;
import static com.miao.maidtools.FurnaceChoice.SMOKER;
import static com.miao.maidtools.FurnaceChoice.resolve;
public class OwnerNotesCheck {
    public static void main(String[] args){
        var b=new CompoundTag();
        edit(b,parse("以后叫我少爷吧"),4);edit(b,parse("今天叫我队长"),4);
        if(!get(b,"称呼",4).equals("队长") || !get(b,"称呼",5).equals("少爷"))throw new AssertionError("scope");
        edit(b,parse("以后我挖矿的时候不要一直说话"),5);
        edit(b,parse("以后烤肉只能用烟熏炉"),5);
        var order=resolve("普通熔炉","smoker");String policy=get(b,"烹饪",5);
        if(furnace(policy,order,true).required()!=FURNACE || furnace(policy,order,false).required()!=SMOKER)throw new AssertionError("precedence");
        edit(b,parse("忘记烹饪偏好"),5);if(!get(b,"烹饪",5).isEmpty())throw new AssertionError("forget");
        edit(b,parse("撤销上次偏好"),5);
        if(!get(b,"烹饪",5).equals(policy)||parse("这次用普通熔炉")!=null || parse("以后不要叫我小明")!=null || parse("以后烤肉用高炉？")!=null)throw new AssertionError("undo or intent");
        System.out.println("Owner notes: scoped expiry, explicit precedence, ambiguity, undo passed");
    }
}
