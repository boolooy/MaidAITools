package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.response.ResponseChat;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMClient;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMMessage;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.openai.response.Message;
import com.github.tartaricacid.touhoulittlemaid.config.subconfig.AIConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitDataAttachment;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.extensions.IEntityExtension;

/** The crafter owns the order; the world index reserves the miner even across chunk unloads. */
final class TeamSupplies {
    private TeamSupplies() {}

    private static final class Assignments extends SavedData {
        final CompoundTag members;
        Assignments(CompoundTag members) { this.members = members; }
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) { return members.copy(); }
    }

    private static Assignments assignments(EntityMaid maid) {
        return maid.getServer().overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(
                () -> new Assignments(new CompoundTag()), (tag, lookup) -> new Assignments(tag), null), "maid_ai_tools_supply_teams");
    }

    private static CompoundTag data(EntityMaid maid) { return ((IEntityExtension) maid).getPersistentData(); }
    static boolean assignedMiner(EntityMaid m) { return assignments(m).members.contains(m.getStringUUID()) || TeamOrder.active(m); }
    static boolean legacyBoxBusy(EntityMaid m) { return assignments(m).members.contains("box:"+data(m).getCompound(TaskOutput.BOX).getUUID("id")); }
    static boolean assignedTo(EntityMaid m, CompoundTag order) {
        var index = assignments(m).members;
        return index.hasUUID(m.getStringUUID()) && order.hasUUID("orderId") && index.getUUID(m.getStringUUID()).equals(order.getUUID("orderId"));
    }

    static String start(List<EntityMaid> owned, String[] args) {
        if (args.length != 3 && args.length != 5) return "用法：---协作备货 矿工名 工匠名 [铁镐数 火把数]";
        var miners = owned.stream().filter(m -> m.getName().getString().contains(args[1])).toList();
        var crafters = owned.stream().filter(m -> m.getName().getString().contains(args[2])).toList();
        if (miners.size()!=1 || crafters.size()!=1) return "两名成员都要已加载，且名字各自只能匹配一人。";
        var miner = miners.getFirst();
        var crafter = crafters.getFirst();
        if (miner==crafter || miner.level()!=crafter.level()) return "请选择同维度的两名不同女仆。";
        if (!TaskOutput.bound(miner) || !data(miner).getCompound(TaskOutput.BOX).equals(data(crafter).getCompound(TaskOutput.BOX))) return "请让两人绑定同一个成品箱（双箱请指向同一半）。";
        String boxKey = "box:"+data(miner).getCompound(TaskOutput.BOX).getUUID("id");
        if (TeamOrder.boxBusy(miner)) return "这个交接箱已经有协作订单了。";
        if (assignments(miner).members.contains(boxKey)) return "这个交接箱已经有协作订单了。";
        if (MiningSupplies.active(miner) || BusyRegistry.isBusy(miner.getUUID()) || assignedMiner(miner) || assignedMiner(crafter) || MiningSupplies.active(crafter)) return "成员已有任务，尚未组队。";
        String shortage = MaidHealing.shortage(miner);
        if (shortage!=null) return shortage;
        int picks = 2, torches = 64;
        if (args.length==5) {
            try { picks = Integer.parseInt(args[3]); torches = Integer.parseInt(args[4]); }
            catch (NumberFormatException e) { return "数量请用非负整数。"; }
            if (picks<0 || torches<0) return "数量不能为负。";
        }
        String result = MiningSupplies.command(crafter,"stock",picks,torches,"owner");
        if (!MiningSupplies.active(crafter)) return result;
        var o = data(crafter).getCompound(MiningSupplies.KEY);
        o.putUUID("orderId", UUID.randomUUID());
        o.putUUID("miner",miner.getUUID());
        o.putString("minerName",miner.getName().getString());
        var index = assignments(miner);
        index.members.putUUID(miner.getStringUUID(),o.getUUID("orderId"));
        index.members.putUUID(boxKey,o.getUUID("orderId"));
        o.putString("teamBoxKey",boxKey);
        index.setDirty();
        return miner.getName().getString()+"采矿，"+crafter.getName().getString()+"加工。"+result;
    }

    static String status(CompoundTag o) {
        return o.hasUUID("miner") ? "矿工"+o.getString("minerName")+"："+o.getString("mineState")+"；" : "";
    }

    static void release(EntityMaid crafter, CompoundTag o) {
        if (!o.hasUUID("miner")) return;
        var index = assignments(crafter);
        String key = o.getUUID("miner").toString();
        if (!index.members.hasUUID(key) || !index.members.getUUID(key).equals(o.getUUID("orderId"))) return;
        index.members.remove(key);
        index.members.remove(o.getString("teamBoxKey"));
        index.setDirty();
        for (var level : crafter.getServer().getAllLevels()) {
            if (level.getEntity(o.getUUID("miner")) instanceof EntityMaid miner) MiningManager.stopSupplyBatch(miner,o.getUUID("orderId"));
        }
    }

    static void resetDecision(CompoundTag o) {
        o.remove("choiceKey"); o.remove("request"); o.remove("failedIron"); o.remove("failedCoal"); o.remove("lastWarning");
    }

    static void batchFinished(EntityMaid miner, UUID order, boolean iron, int yield) {
        if (yield==0) data(miner).putUUID(iron ? "failedIronBatch" : "failedCoalBatch",order);
    }

    static void tick(EntityMaid crafter, CompoundTag o, int iron, int coal, int picks, int torches) {
        var level = (ServerLevel)crafter.level();
        if (!(level.getEntity(o.getUUID("miner")) instanceof EntityMaid miner) || !miner.isAlive() || !java.util.Objects.equals(crafter.getOwnerUUID(),miner.getOwnerUUID())) {
            o.putString("mineState","等待同维度队友"); return;
        }
        UUID order = o.getUUID("orderId");
        var index = assignments(miner).members;
        if (!index.hasUUID(miner.getStringUUID()) || !order.equals(index.getUUID(miner.getStringUUID())) || !data(miner).getCompound(TaskOutput.BOX).equals(data(crafter).getCompound(TaskOutput.BOX))) {
            o.putString("mineState","分工或成品箱已变化，请取消后重新组队"); return;
        }
        if (BusyRegistry.isBusy(miner.getUUID()) || FoodVisit.away(miner.getUUID())) return;
        if (TaskOutput.awaitingDelivery(miner)) { o.putString("mineState","等待上一批入箱"); return; }
        for (String resource : List.of("Iron","Coal")) {
            String key = "failed"+resource+"Batch";
            if (data(miner).hasUUID(key) && order.equals(data(miner).getUUID(key))) {
                o.putBoolean("failed"+resource,true); data(miner).remove(key);
            }
        }
        if (iron+coal==0) { o.putString("mineState","原料已齐，等工匠加工"); return; }
        String shortage = MaidHealing.shortage(miner);
        if (shortage!=null) { o.putString("mineState",shortage); return; }
        boolean canIron = iron>0 && !o.getBoolean("failedIron");
        boolean canCoal = coal>0 && !o.getBoolean("failedCoal");
        if (!canIron && !canCoal) {
            String warning = "没有采到所需原料。请补货，或带矿工换个矿点，再对工匠说“继续备货”。";
            o.putString("mineState",warning);
            if (!o.getBoolean("lastWarning") && TaskStatus.askOwner(crafter,warning)) o.putBoolean("lastWarning",true);
            return;
        }
        String choice = canIron ? "IRON" : "COAL";
        if (canIron && canCoal) {
            String key = iron+":"+coal+":"+picks+":"+torches;
            if (!o.contains("request") && !key.equals(o.getString("choiceKey"))) {
                o.putString("choiceKey",key); o.putString("choice",choice);
                ask(crafter,o,iron,coal,picks,torches);
            }
            if (o.contains("request") && level.getGameTime()<o.getLong("deadline")) { o.putString("mineState","判断下一批先采哪种矿"); return; }
            o.remove("request");
            if (!key.equals(o.getString("choiceKey"))) return;
            choice = o.getString("choice");
        }
        o.remove("request");
        boolean mineIron = choice.equals("IRON");
        int batch = Math.min(4,mineIron ? iron : coal);
        String error = MiningManager.startSupplyBatch(miner,order,mineIron ? Blocks.IRON_ORE : Blocks.COAL_ORE,batch);
        if (error!=null) {
            o.putString("mineState",error);
            if (!error.equals(o.getString("startError")) && TaskStatus.askOwner(crafter,error)) o.putString("startError",error);
            return;
        }
        o.remove("startError");
        o.putString("mineState", "在采"+(mineIron ? "铁" : "煤")+"（本批最多"+batch+"块）");
    }

    private static void ask(EntityMaid crafter, CompoundTag o, int iron, int coal, int picks, int torches) {
        if (!AIConfig.LLM_ENABLED.get() || !(crafter.getOwner() instanceof ServerPlayer owner)
                || ((net.neoforged.neoforge.attachment.IAttachmentHolder)owner).getData(InitDataAttachment.CHAT_TOKENS).get()>=AIConfig.MAX_TOKENS_PER_PLAYER.get()) return;
        var manager = crafter.getAiChatManager();
        var site = manager.getLLMSite();
        if (site==null || !site.enabled()) return;
        var server = crafter.getServer();
        UUID token = UUID.randomUUID();
        o.putUUID("request",token); o.putLong("deadline",crafter.level().getGameTime()+40);
        String prompt = "矿工刚空闲，工匠加工，主人供木料。还需铁镐"+picks+"、火把"+torches+"；原料净缺粗铁"+iron+"、煤"+coal+"（含燃料）。选择下一小批矿，优先解除加工瓶颈。仅回答 IRON 或 COAL。";
        var callback = new LLMCallback(manager,List.of(LLMMessage.userChat(crafter,prompt)),true) {
            private void answer(String text) {
                server.execute(() -> {
                    if (crafter.isRemoved() || data(crafter).getCompound(MiningSupplies.KEY)!=o || !o.hasUUID("request") || !token.equals(o.getUUID("request"))) return;
                    o.remove("request");
                    if (crafter.level().getGameTime() < o.getLong("deadline") && ("COAL".equals(text) || "IRON".equals(text))) {
                        o.putString("choice",text);
                        MaidAiToolsMod.LOGGER.info("supply team {} model chose {} for {}",o.getUUID("orderId"),text,o.getString("choiceKey"));
                    }
                });
            }
            @Override public boolean shouldCacheTokenUsage() { return false; }
            @Override public void onSuccess(ResponseChat response) { answer(response.getChatText().trim()); }
            @Override public void onFailure(HttpRequest request, Throwable error, int status) { answer(""); }
            @Override public void onFunctionCall(Message msg, LLMClient client) { answer(""); }
        };
        callback.needAddTools = false;
        try { site.client().chat(callback); }
        catch (RuntimeException e) { o.remove("request"); }
    }
}
