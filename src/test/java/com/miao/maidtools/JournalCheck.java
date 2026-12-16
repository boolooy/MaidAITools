package com.miao.maidtools;

import java.util.UUID;
import java.io.*;
import net.minecraft.nbt.*;

public class JournalCheck {
    public static void main(String[] args)throws Exception {
        var book=new CompoundTag();var who=UUID.randomUUID();
        for(int i=0;i<40;i++){
            var e=new CompoundTag();e.putLong("time",i);e.putString("kind",i==39?"收到":"分给");e.putUUID("who",who);
            e.putString("name","private name");e.putString("dim","private location");JournalEntries.append(book,e);
        }
        var bytes=new ByteArrayOutputStream();NbtIo.write(book,new DataOutputStream(bytes));
        var copy=NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        var events=copy.getList("events",Tag.TAG_COMPOUND);
        if(events.size()!=32 || events.getCompound(0).getLong("time")!=8)throw new AssertionError("history bound");
        if(!JournalEntries.shared(copy,who).equals("乙曾经分给甲一份口粮") || !JournalEntries.shared(copy,UUID.randomUUID()).isEmpty())throw new AssertionError("partner or disclosure");
        var oldest=JournalEntries.select(copy,who,"第一次分给",true,false,false,false);
        if(oldest.size()!=2 || oldest.getLast().getLong("time")!=0)throw new AssertionError("firsts lost");
        var legacy=new CompoundTag();legacy.put("events",events.copy());JournalEntries.index(legacy);JournalEntries.index(legacy);
        if(legacy.getInt("care")!=31)throw new AssertionError("backfill repeated");
        var pet=UUID.randomUUID();
        for(int i=0;i<3;i++){
            var e=new CompoundTag();e.putUUID("who",pet);e.putString("kind","轻抚");e.putLong("time",50+i);JournalEntries.append(copy,e);
        }
        var pets=copy.getList("pets",Tag.TAG_COMPOUND);
        if(pets.size()!=1 || !JournalEntries.petStage(pets.getCompound(0).getInt("touches")).equals("熟悉"))throw new AssertionError("pet identity");
        if(!JournalEntries.select(copy,null,"还记得宠物吗",true,false,false,true).stream().allMatch(e->pet.equals(e.getUUID("who"))))throw new AssertionError("topic");
        if(!JournalEntries.select(copy,UUID.randomUUID(),"回忆",true,false,false,false).isEmpty())throw new AssertionError("unrelated peer");
        if(!JournalEntries.select(copy,null,"难忘",true,false,false,false).getFirst().getString("kind").equals("收到"))throw new AssertionError("priority");
        if(!JournalEntries.select(copy,null,"最近",true,false,false,false).getFirst().getString("kind").equals("轻抚"))throw new AssertionError("recency");
        var site=new CompoundTag();
        if(JournalEntries.revisit(site,1300,1) || JournalEntries.revisit(site,100,32) || JournalEntries.revisit(site,1199,9)
                || !JournalEntries.revisit(site,1200,9) || JournalEntries.revisit(site,3000,1))throw new AssertionError("return cooldown");
        System.out.println("Journal NBT, retention, migration, pet identity, relevance, isolation and revisit checks passed");
    }
}
