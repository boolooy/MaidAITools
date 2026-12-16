package com.miao.maidtools;

import net.neoforged.neoforge.items.IItemHandlerModifiable;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.response.ResponseChat;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMClient;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMMessage;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.openai.response.Message;
import com.github.tartaricacid.touhoulittlemaid.config.subconfig.AIConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitDataAttachment;
import com.google.gson.JsonParser;
import com.miao.maidtools.tool.CraftItemTool;
import com.miao.maidtools.tool.MineBlockTool;
import com.miao.maidtools.tool.MakePotionTool;
import net.minecraft.world.item.Items;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import java.net.http.HttpRequest;
import java.util.*;

/** One server-owned order, shared by all participants. Model output is data, never chat commands. */
final class TeamOrder extends SavedData {
    /** Owner-online ticks an unfinished step waits for a member who is unloaded, stored or dead. */
    private static final int ABSENT_LIMIT_TICKS = 6000;
    private final CompoundTag root;
    private TeamOrder(CompoundTag root) { this.root = root; }
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) { return root.copy(); }
    private static TeamOrder store(MinecraftServer s) {
        return s.overworld().getDataStorage().computeIfAbsent(new Factory<>(() -> new TeamOrder(new CompoundTag()),
                (tag, lookup) -> new TeamOrder(tag), null), "maid_ai_tools_team_orders");
    }
    private static CompoundTag box(EntityMaid m) { return ((IEntityExtension)m).getPersistentData().getCompound(TaskOutput.BOX); }
    private CompoundTag find(UUID member) {
        for (String key : root.getAllKeys()) {
            var o = root.getCompound(key);
            if (o.getCompound("names").contains(member.toString())) return o;
        }
        return null;
    }
    static boolean active(EntityMaid m) { return store(m.getServer()).find(m.getUUID()) != null; }
    static String voiceId(EntityMaid m) {
        var o=store(m.getServer()).find(m.getUUID());
        return o==null?"":o.getString("key");
    }

    static String voiceStatus(EntityMaid m,String id,boolean query) {
        if(!voiceId(m).equals(id))return "原协作单已结束。";
        return query?reply(m,"全队进度"):"这是多工序规划单，暂不能直接修改单项数量；原单保持不变。";
    }
    static boolean boxBusy(EntityMaid m) {
        var root = store(m.getServer()).root;
        return root.getAllKeys().stream().anyMatch(k -> root.getCompound(k).getCompound("box").equals(box(m)));
    }
    private static String stack(ItemStack s) { return s.isEmpty() ? "空" : BuiltInRegistries.ITEM.getKey(s.getItem())+"×"+s.getCount()+(s.isDamageableItem()?"(耐久"+(s.getMaxDamage()-s.getDamageValue())+")":""); }
    private static String inventory(IItemHandler slots) {
        var list = new StringJoiner(",");
        for (int i=0;i<slots.getSlots();i++) if (!slots.getStackInSlot(i).isEmpty()) list.add(stack(slots.getStackInSlot(i)));
        return list.toString();
    }
    static String start(ServerPlayer owner, List<EntityMaid> owned, String[] args) {
        if (args.length==3 || (args.length==5 && args[3].matches("\\d+") && args[4].matches("\\d+"))) return TeamSupplies.start(owned,args);
        var members = new ArrayList<EntityMaid>();
        int i=1;
        while (i<args.length) {
            String name=args[i];
            var hits=owned.stream().filter(m -> m.getName().getString().equals(name)).toList();
            if (hits.isEmpty()) break;
            if (hits.size()!=1 || members.contains(hits.getFirst())) return "名字重复或不唯一："+name;
            members.add(hits.getFirst()); i++;
        }
        if (members.size()<2 || i==args.length) return "用法：---协作备货 女仆全名 女仆全名 [更多全名] 任务目标";
        var lead=members.getFirst();
        var dest=TaskOutput.destination(lead);
        if (!TaskOutput.bound(lead) || dest==null) return "请先绑定并加载共用成品箱。";
        if (boxBusy(lead) || TeamSupplies.legacyBoxBusy(lead)) return "共用箱已有协作订单。";
        String goal=String.join(" ",Arrays.copyOfRange(args,i,args.length));
        String[] clauses=goal.split("[,，]",-1);
        for (int n=0;n<clauses.length;n++) {
            clauses[n]=clauses[n].strip();
            if (clauses[n].isEmpty()) return "每个逗号之间都要写一项目标，例如：16个煤炭，32根火把。";
        }
        var names=new CompoundTag();
        StringBuilder roster=new StringBuilder();
        for (var m:members) {
            if (!m.isAlive() || m.level()!=lead.level() || !box(m).equals(box(lead))) return "所有成员须在同一维度，绑定同一成品箱。";
            if (TeamSupplies.assignedMiner(m) || MiningSupplies.active(m) || BusyRegistry.isBusy(m.getUUID()) || FoodVisit.away(m.getUUID())) return m.getName().getString()+"已有任务。";
            names.putString(m.getStringUUID(),m.getName().getString());
            roster.append('\n').append(members.indexOf(m)+1).append(':').append(m.getName().getString()).append(" 好感等级").append(m.getFavorabilityManager().getLevel()).append(" 主手").append(stack(m.getMainHandItem())).append(" 副手").append(stack(m.getOffhandItem())).append(" 背包:").append(inventory(m.getMaidInv()));
        }
        var manager=lead.getAiChatManager(); var site=manager.getLLMSite();
        if (!AIConfig.LLM_ENABLED.get() || site==null || !site.enabled() || ((IAttachmentHolder)owner).getData(InitDataAttachment.CHAT_TOKENS).get()>=AIConfig.MAX_TOKENS_PER_PLAYER.get()) return "当前模型不可用或额度不足，未开工。";
        var server=owner.getServer(); var db=store(server); String key=UUID.randomUUID().toString();
        var o=new CompoundTag(); o.putString("key",key); o.putUUID("owner",owner.getUUID()); o.put("box",box(lead).copy()); o.put("names",names); o.putString("goal",goal);
        o.putLong("timeout",server.overworld().getGameTime()+1200); db.root.put(key,o); db.setDirty();
        String prompt="统筹女仆协作。主人目标："+goal+"\n成员编号从1起："+roster+"\n共用箱库存："+inventory(dest)+"\n按好感效率、现有材料、工具和耐久分工。利用所有成员，同种工作可拆分数量。steps数组内每步格式 {\"worker\":1,\"phase\":1,\"op\":\"mine\",\"id\":\"minecraft:coal_ore\",\"count\":4}。同阶段并行，前一阶段完全结束再执行下一阶段；需要额外原料时先生产足额再加工。mine按方块数；smelt按输入物品id及通常1:1成品数量；craft按新增成品个数，可用自己背包及共用箱递归合成。产物自动送箱。烧炼燃料优先用煤或木炭。不能完成时返回空对象，不得另选目标或增加无关操作。最多32步，每步1到64。";
        prompt+="\n最终仅输出JSON对象，结构 {\"deliveries\":[{\"clause\":1,\"item\":\"minecraft:coal\",\"count\":16}],\"steps\":[...]}。以下每一条是独立的入箱要求，按编号逐条翻译为一个最终交付物品及数量，不可省略、合并或改变数量。挖矿按实际掉落物填交付物。目标产物即使也是另一项的原料或燃料，仍须在箱内足额保留；重复物品数量累加。规划steps时另外采集/生产消耗的材料，目标箱中仅超出交付量的库存可以用于加工。";
        prompt=prompt.replace("不能完成时返回空对象","尽量安排可执行部分");
        prompt+="若个别目标超出支持的工序或完全没有获取途径，保留其deliveries条目，填clause和unavailable（具体原因），不要编造物品或工序。不要因个别目标不可行而放弃其他目标；无合适工作的队员可空闲。已在箱内的有效目标仍填写item/count。";
        prompt+="每个smelt步骤另填clause（对应目标编号，从1起）和furnace（指定烟熏炉用smoker，高炉blast_furnace，普通熔炉furnace，未指定auto）。";
        prompt=prompt.replace("前一阶段完全结束再执行下一阶段","无依赖的步骤可跨阶段执行");
        prompt+="每一步都写needs数组，填必须先完成的steps编号（从1开始，依赖步骤的phase必须更小），无依赖写[]。不同目标互不依赖时不要串行。按箱内缺口安排工作。";
        for(int n=0;n<clauses.length;n++) prompt+="\n"+(n+1)+". "+clauses[n];
        prompt+="\n也支持plant播种、harvest收割并补种：id用成品物品minecraft:wheat/carrot/potato/beetroot，count为株数。有空耕地才能种，女仆取真实种子；需要作物入箱必须排收割，允许等待自然成熟；不同成员须能到同一片田。brew炼普通药水：id用基础药水注册名，如minecraft:night_vision，count为瓶数，每步最多3瓶。交付药水必须写item=minecraft:potion并额外提供potion字段（同药水注册名），不可混用不同效果。炼药需附近空酿造台、水瓶、燃料及完整材料链。";
        var callback=new LLMCallback(manager,List.of(LLMMessage.userChat(lead,prompt)),true) {
            private void accept(String text) { server.execute(() -> {
                if (!db.root.contains(key) || !o.contains("timeout")) return;
                try {
                    parse(text,members,clauses,o); o.remove("timeout"); db.setDirty();
                    var currentBox=TaskOutput.destination(lead); if(currentBox!=null)reserve(o,currentBox);
                    notifyOwner(server,o,"分工已确定。"+status(o,null));
                } catch (RuntimeException e) { db.finish(server,key,o,"模型未返回可执行的完整分工，未开工。",true); }
            }); }
            @Override public boolean shouldCacheTokenUsage(){return false;}
            @Override public void onSuccess(ResponseChat r){accept(r.getChatText());}
            @Override public void onFailure(HttpRequest r,Throwable t,int status){accept("");}
            @Override public void onFunctionCall(Message msg,LLMClient client){accept("");}
        };
        callback.needAddTools=false;
        try { site.client().chat(callback); } catch(RuntimeException e) { db.root.remove(key); db.setDirty(); return "模型请求失败，未开工。"; }
        return "正在按成员装备、库存和好感度安排："+goal;
    }
    private static void parse(String text,List<EntityMaid> members,String[] clauses,CompoundTag order) {
        String clean=text.trim().replaceFirst("^```(?:json)?\\s*","").replaceFirst("\\s*```$","");
        var plan=JsonParser.parseString(clean).getAsJsonObject();
        var goals=plan.getAsJsonArray("deliveries");
        if(goals.size()!=clauses.length) throw new IllegalArgumentException();
        var deliveries=new ListTag();
        for(int i=0;i<clauses.length;i++) {
            var goal=goals.get(i).getAsJsonObject();
            int number=goal.get("clause").getAsBigDecimal().intValueExact();
            if(number!=i+1)throw new IllegalArgumentException();
            if(goal.has("unavailable") && !goal.has("item")) {
                var target=new CompoundTag(); String reason=goal.get("unavailable").getAsString().strip();
                if(reason.isEmpty())throw new IllegalArgumentException();
                target.putString("label",clauses[i]); target.putString("unavailable",reason); deliveries.add(target); continue;
            }
            int count=goal.get("count").getAsBigDecimal().intValueExact();
            var item=ResourceLocation.parse(goal.get("item").getAsString());
            if(number!=i+1 || count<=0 || count>2048 || !BuiltInRegistries.ITEM.containsKey(item) || BuiltInRegistries.ITEM.get(item)==net.minecraft.world.item.Items.AIR) throw new IllegalArgumentException();
            var target=new CompoundTag(); target.putString("label",clauses[i]); target.putString("item",item.toString()); target.putInt("count",count);
            if(item.toString().equals("minecraft:potion")) {
                String potion=ResourceLocation.parse(goal.get("potion").getAsString()).toString();
                if(!validPotion(potion) && !potion.equals("minecraft:water")) throw new IllegalArgumentException();
                target.putString("potion",potion);
            }
            deliveries.add(target);
        }
        var array=plan.getAsJsonArray("steps"); var steps=new ListTag();
        if (array.size()>32) throw new IllegalArgumentException();
        for (var e:array) {
            var j=e.getAsJsonObject(); var worker=members.get(j.get("worker").getAsBigDecimal().intValueExact()-1);
            int phase=j.get("phase").getAsBigDecimal().intValueExact(), count=j.get("count").getAsBigDecimal().intValueExact();
            var op=j.get("op").getAsString(); var id=ResourceLocation.parse(j.get("id").getAsString());
            if (phase<1 || phase>32 || count<1 || count>64) throw new IllegalArgumentException();
            boolean valid=switch(op) {
                case "mine" -> BuiltInRegistries.BLOCK.containsKey(id) && !MineBlockTool.forbidden(BuiltInRegistries.BLOCK.get(id));
                case "brew" -> validPotion(id.toString()) && count<=3;
                case "plant","harvest" -> CropHarvester.cropFor(BuiltInRegistries.ITEM.get(id))!=null;
                case "smelt","craft" -> BuiltInRegistries.ITEM.containsKey(id) && !id.toString().equals("minecraft:air");
                default -> false;
            };
            var s=new CompoundTag(); s.putUUID("member",worker.getUUID()); s.putUUID("token",UUID.randomUUID()); s.putInt("phase",phase); s.putInt("count",count); s.putString("op",op); s.putString("id",id.toString());
            if(j.has("needs")){
                try{
                    var needs=j.getAsJsonArray("needs");if(needs.size()>32)throw new IllegalArgumentException();
                    int[] refs=new int[needs.size()];for(int i=0;i<refs.length;i++)refs[i]=needs.get(i).getAsBigDecimal().intValueExact();
                    s.putIntArray("needs",refs);
                }catch(RuntimeException ex){s.putIntArray("needs",new int[]{-1});}
            }
            if(op.equals("smelt")){
                int n=j.has("clause") && j.get("clause").isJsonPrimitive() && j.get("clause").getAsJsonPrimitive().isNumber()?j.get("clause").getAsInt():0;
                s.putString("furnaceGoal",n>0 && n<=clauses.length?clauses[n-1]:order.getString("goal"));
                if(j.has("furnace") && j.get("furnace").isJsonPrimitive())s.putString("furnace",j.get("furnace").getAsString());
            }
            if(!valid){s.putBoolean("unsupported",true);s.putString("blocked","该工序不支持此目标或数量："+op+" "+id);}
            steps.add(s);
        }
        ProductionGraph.validate(steps);
        order.put("steps",steps); order.put("deliveries",deliveries);
    }

    /** Allocate physical box stacks to the written clauses in order, once per inventory operation. */
    private static int[] reserve(CompoundTag order,IItemHandler box) {
        int[] locked=new int[box.getSlots()];
        for(var tag:order.getList("deliveries",Tag.TAG_COMPOUND)) {
            var goal=(CompoundTag)tag;
            if(goal.contains("unavailable"))continue;
            Item item=BuiltInRegistries.ITEM.get(ResourceLocation.parse(goal.getString("item")));
            int needed=goal.getInt("count");
            for(int i=0;i<locked.length && needed>0;i++) {
                var stack=box.getStackInSlot(i);
                if(!stack.is(item) || goal.contains("potion") && !StationManager.matchesPotion(stack,goal.getString("potion"))) continue;
                int take=Math.min(needed,stack.getCount()-locked[i]); locked[i]+=take; needed-=take;
            }
            goal.putInt("boxed",goal.getInt("count")-needed);
        }
        return locked;
    }

    /** Crafting (including recursive recipes) and furnace withdrawals see only the surplus. */
    private record Surplus(net.neoforged.neoforge.items.IItemHandlerModifiable box,int[] locked) implements net.neoforged.neoforge.items.IItemHandlerModifiable {
        public int getSlots(){return box.getSlots();}
        public ItemStack getStackInSlot(int slot){var s=box.getStackInSlot(slot);return s.copyWithCount(Math.max(0,s.getCount()-locked[slot]));}
        public ItemStack extractItem(int slot,int amount,boolean simulate){return box.extractItem(slot,Math.min(amount,getStackInSlot(slot).getCount()),simulate);}
        public ItemStack insertItem(int slot,ItemStack stack,boolean simulate){return box.insertItem(slot,stack,simulate);}
        public int getSlotLimit(int slot){return box.getSlotLimit(slot);}
        public boolean isItemValid(int slot,ItemStack stack){return box.isItemValid(slot,stack);}
        public void setStackInSlot(int slot,ItemStack stack){throw new UnsupportedOperationException("Use extractItem/insertItem");}
    }
    private static ListTag steps(CompoundTag o){return o.getList("steps",Tag.TAG_COMPOUND);}
    private static EntityMaid loaded(MinecraftServer server,UUID id) {
        for(var level:server.getAllLevels()) if(level.getEntity(id) instanceof EntityMaid m) return m;
        return null;
    }
    static void progress(EntityMaid m,UUID token,int amount){
        var db=store(m.getServer()); var o=db.find(m.getUUID()); if(o==null)return;
        for(var tag:steps(o)){var s=(CompoundTag)tag; if(token.equals(s.getUUID("token"))){s.putInt("done",s.getInt("done")+amount);db.setDirty();return;}}
    }
    static void tick(MinecraftServer server){
        var db=store(server);
        var reports=db.root.getCompound("ownerReports");
        for(String owner:List.copyOf(reports.getAllKeys())){
            var player=server.getPlayerList().getPlayer(UUID.fromString(owner)); if(player==null)continue;
            for(var report:reports.getList(owner,Tag.TAG_STRING))player.sendSystemMessage(Component.literal(report.getAsString()));
            reports.remove(owner); db.setDirty();
        }
        for(String key:List.copyOf(db.root.getAllKeys())) {
            if(key.equals("ownerReports"))continue;
            var o=db.root.getCompound(key);
            if(o.contains("timeout")) {if(server.overworld().getGameTime()>=o.getLong("timeout")) db.finish(server,key,o,"规划超时，未开工。",true); continue;}
            int progress=steps(o).stream().mapToInt(t->((CompoundTag)t).getInt("done")).sum();
            for(var t:steps(o)){var s=(CompoundTag)t;
                if(s.contains("blocked") && s.contains("blockedAt") && progress>s.getInt("blockedAt"))s.remove("blocked");
            }
            int phase=ProductionGraph.phase(steps(o),server.overworld().getGameTime());
            if(phase==Integer.MAX_VALUE){
                if(o.contains("deliveries")) {
                    var member=o.getCompound("names").getAllKeys().stream().map(UUID::fromString).map(id->loaded(server,id)).filter(m->m!=null && box(m).equals(o.getCompound("box"))).findFirst().orElse(null);
                    var dest=member==null?null:TaskOutput.destination(member);
                    if(dest!=null)reserve(o,dest);
                    boolean shortfall=o.getList("deliveries",Tag.TAG_COMPOUND).stream().map(t->(CompoundTag)t).anyMatch(g->g.contains("unavailable") || g.getInt("boxed")<g.getInt("count"));
                    boolean blocked=steps(o).stream().anyMatch(t->((CompoundTag)t).contains("blocked"));
                    if(shortfall || blocked || dest==null){
                        String why=dest==null?"共用箱不可访问，入箱数为上次核对值。":blocked?"未完成工序的原因见下方。":"现有分工没有产出足够的目标成品。";
                        db.finish(server,key,o,"可执行部分已收工。"+why,true);continue;
                    }
                }
                db.finish(server,key,o,"协作已完成。",false);continue;
            }
            for(var t:steps(o)) {
                var s=(CompoundTag)t;if(!ProductionGraph.ready(steps(o),s,phase))continue;
                var m=loaded(server,s.getUUID("member"));
                if(m==null || !m.isAlive()){
                    // Counted only while the owner is online: a logged-off owner's maids are unloaded by
                    // design and the order should still be there when they return.
                    if((s.contains("running") || s.getInt("done")<s.getInt("count")) && server.getPlayerList().getPlayer(o.getUUID("owner"))!=null){
                        int absent=s.getInt("absent")+20;
                        if(absent>=1200 && !s.contains("running") && !s.contains("substitute") && s.getInt("done")==0 && !s.contains("wait")){
                            var replacement=standIn(server,o,s);
                            if(replacement!=null){
                                s.putUUID("substitute",s.getUUID("member"));s.putUUID("member",replacement.getUUID());s.remove("absent");db.setDirty();
                                notifyOwner(server,o,"原成员未到场，未开始的工序 "+s.getString("id")+" 改由 "+replacement.getName().getString()+" 尝试。 ");continue;
                            }
                        }
                        if(absent>=ABSENT_LIMIT_TICKS){s.remove("absent");s.remove("running");db.block(server,o,s,"成员不在场（未加载、被收回或阵亡）超过五分钟");}
                        else s.putInt("absent",absent);
                        db.setDirty();
                    }
                    continue;
                }
                if(s.contains("absent")){s.remove("absent");db.setDirty();if(!ProductionGraph.ready(steps(o),s,phase))continue;}
                if (!o.getUUID("owner").equals(m.getOwnerUUID()) || !o.getCompound("box").equals(box(m))) {db.block(server,o,s,"主人或绑定箱已变更"); continue;}
                UUID token=s.getUUID("token");
                if(s.contains("running")) {
                    if(MiningManager.hasTeamStep(m,token)||SmeltManager.hasTeamStep(m,token)||StationManager.hasTeamStep(m,token))continue;
                    s.remove("running");db.setDirty();
                     if(s.getInt("done")<s.getInt("count")) db.block(server,o,s,s.contains("endReason")?s.getString("endReason"):"子任务中断，未取得足量成品");
                    continue;
                }
                int left=s.getInt("count")-s.getInt("done");
                if(left<=0 || BusyRegistry.isBusy(m.getUUID()) || FoodVisit.away(m.getUUID()))continue;
                if(s.contains("wait") && server.overworld().getGameTime()<s.getLong("retry"))continue;
                s.remove("wait");
                var dest=TaskOutput.destination(m);
                if(dest==null || TaskOutput.awaitingDelivery(m)){db.block(server,o,s,dest==null?"绑定箱未加载或已被移除":"成品箱无法接收待交付物品");continue;}
                s.remove("endReason");
                String error=MaidHealing.refuseReason(m); if(error==null)error=MaidHealing.shortage(m);
                if(error==null) {
                    var borrowed=new ArrayList<ItemStack>();
                    try {error=execute(m,s,left,new Surplus(dest,reserve(o,dest)),borrowed);} catch(RuntimeException e){MaidAiToolsMod.LOGGER.error("team step failed",e);error="工序执行异常";}
                    if(error!=null || s.contains("wait"))returnUnused(m,borrowed);
                }
                if(error!=null) db.block(server,o,s,error);
                if(s.contains("wait") && s.getString("wait").equals("等待空闲酿造台")){
                    if(ProductionGraph.retry(s,server.overworld().getGameTime())==0)db.block(server,o,s,"酿造台持续占用，已让其他工序先行");
                }else if(s.contains("wait"))s.putLong("retry",server.overworld().getGameTime()+100);
                db.setDirty();
            }
        }
    }
    private static EntityMaid standIn(MinecraftServer server,CompoundTag order,CompoundTag step){
        if(!step.getString("op").matches("craft|mine|smelt"))return null;
        for(String id:order.getCompound("names").getAllKeys()){
            var m=loaded(server,UUID.fromString(id));
            if(m==null || !m.isAlive() || m.getUUID().equals(step.getUUID("member")) || !order.getUUID("owner").equals(m.getOwnerUUID())
                    || !box(m).equals(order.getCompound("box")) || BusyRegistry.isBusy(m.getUUID()) || FoodVisit.away(m.getUUID())
                    || TaskOutput.awaitingDelivery(m) || TaskOutput.destination(m)==null || m.isUsingItem() || m.getTarget()!=null)continue;
            if(steps(order).stream().map(t->(CompoundTag)t).anyMatch(s->m.getUUID().equals(s.getUUID("member")) && ProductionGraph.pending(s) && !s.contains("blocked")))continue;
            if(step.getString("op").equals("mine") && MiningManager.checkHarvestTool(m,BuiltInRegistries.BLOCK.get(ResourceLocation.parse(step.getString("id"))))!=null)continue;
            return m;
        }
        return null;
    }
    private static String execute(EntityMaid m,CompoundTag s,int left,net.neoforged.neoforge.items.IItemHandlerModifiable dest,List<ItemStack> borrowed){
        var id=ResourceLocation.parse(s.getString("id")); UUID token=s.getUUID("token");
        if(s.getString("op").equals("mine")){
            String error=MiningManager.start(m,BuiltInRegistries.BLOCK.get(id),32,left,false);
            if(error==null){MiningManager.linkTeamStep(m,token);s.putBoolean("running",true);} return error;
        }
        if(s.getString("op").equals("brew")) {
            var chain=MakePotionTool.chainFor(id.toString());
            for(var ingredient:chain)takeFromBox(m,dest,ingredient,1,borrowed);
            takeFromBox(m,dest,Items.BLAZE_POWDER,chain.contains(Items.BLAZE_POWDER)?2:1,borrowed);
            takeFromBox(m,dest,MakePotionTool::isWaterBottle,left,borrowed);
            String error=MakePotionTool.start(m,new MakePotionTool.Args(id.toString(),left),token);
            if("等待空闲酿造台".equals(error)){s.putString("wait",error);return null;}
            if(error==null)s.putBoolean("running",true);
            return error;
        }
        Item item=BuiltInRegistries.ITEM.get(id);
        if(s.getString("op").equals("plant") || s.getString("op").equals("harvest")) {
            var crop=CropHarvester.cropFor(item); boolean plant=s.getString("op").equals("plant");
            if(plant)takeFromBox(m,dest,CropHarvester.seedFor(crop),left,borrowed);
            return CropHarvester.farm(m,crop,s,left,plant);
        }
        if(s.getString("op").equals("craft")){
            var result=CraftItemTool.craftForTeam(m,dest,item,left); s.putInt("done",s.getInt("done")+result.made());
            return result.reason();
        }
        takeFromBox(m,dest,item,left,borrowed);
        int fuelNeeded=(left+7)/8;
        if(item!=net.minecraft.world.item.Items.COAL) takeFromBox(m,dest,net.minecraft.world.item.Items.COAL,fuelNeeded,borrowed);
        var carried=MaidInventory.carried(m);
        for(int i=0;i<carried.getSlots();i++){
            var fuel=carried.getStackInSlot(i);
            if(fuel.is(net.minecraft.world.item.Items.COAL) && item!=fuel.getItem()) fuelNeeded-=fuel.getCount();
        }
        if(fuelNeeded>0 && item!=net.minecraft.world.item.Items.CHARCOAL) takeFromBox(m,dest,net.minecraft.world.item.Items.CHARCOAL,fuelNeeded,borrowed);
        FurnaceChoice.Request choice;
        try{choice=FurnaceChoice.resolve(s.getString("furnaceGoal"),s.getString("furnace"));}
        catch(IllegalArgumentException ex){return ex.getMessage();}
        String error=SmeltManager.start(m,item,left,16,choice,FurnaceChoice.named(s.getString("furnaceGoal")));
        if(error==null){SmeltManager.linkTeamStep(m,token);s.putBoolean("running",true);}
        return error;
    }
    private static void takeFromBox(EntityMaid m,IItemHandler box,Item item,int needed,List<ItemStack> borrowed){
        takeFromBox(m,box,s->s.is(item),needed,borrowed);
    }
    private static boolean validPotion(String id){
        return BuiltInRegistries.POTION.containsKey(ResourceLocation.parse(id)) && id.startsWith("minecraft:") && !id.contains(":long_") && !id.contains(":strong_") && MakePotionTool.chainFor(id)!=null;
    }
    private static void takeFromBox(EntityMaid m,IItemHandler box,java.util.function.Predicate<ItemStack> matches,int needed,List<ItemStack> borrowed){
        var bag=MaidInventory.carried(m); for(int i=0;i<bag.getSlots();i++)if(matches.test(bag.getStackInSlot(i)))needed-=bag.getStackInSlot(i).getCount();
        for(int i=0;i<box.getSlots() && needed>0;i++)if(matches.test(box.getStackInSlot(i))){
            var part=box.extractItem(i,needed,true); int fit=part.getCount()-ItemHandlerHelper.insertItemStacked(bag,part,true).getCount();
            if(fit>0){var pulled=box.extractItem(i,fit,false); var rest=ItemHandlerHelper.insertItemStacked(bag,pulled,false); int moved=pulled.getCount()-rest.getCount(); needed-=moved; borrowed.add(pulled.copyWithCount(moved)); if(!rest.isEmpty())TaskOutput.give(m,rest);}
        }
    }
    private static void returnUnused(EntityMaid m,List<ItemStack> borrowed){
        var bag=MaidInventory.carried(m);
        for(var stack:borrowed){
            int left=stack.getCount();
            for(int i=0;i<bag.getSlots() && left>0;i++)if(ItemStack.isSameItemSameComponents(stack,bag.getStackInSlot(i))){
                var returned=bag.extractItem(i,left,false); left-=returned.getCount(); TaskOutput.give(m,returned);
            }
        }
    }
    private void block(MinecraftServer server,CompoundTag o,CompoundTag s,String reason){
        s.remove("wait"); s.putString("blocked",reason); s.putInt("blockedAt",steps(o).stream().mapToInt(t->((CompoundTag)t).getInt("done")).sum()); setDirty();
    }
    static void endReason(EntityMaid maid,UUID token,String reason){
        if(maid==null || token==null || reason==null)return;
        var db=store(maid.getServer()); var order=db.find(maid.getUUID()); if(order==null)return;
        for(var tag:steps(order)){var step=(CompoundTag)tag;if(token.equals(step.getUUID("token"))){step.putString("endReason",reason);db.setDirty();return;}}
    }
    private static void notifyOwner(MinecraftServer server,CompoundTag o,String msg){var p=server.getPlayerList().getPlayer(o.getUUID("owner"));if(p!=null)p.sendSystemMessage(Component.literal(msg));}
    private void finish(MinecraftServer server,String key,CompoundTag o,String reason,boolean notify){
        for(String id:o.getCompound("names").getAllKeys()){
              var m=loaded(server,UUID.fromString(id)); if(m!=null && o.getUUID("owner").equals(m.getOwnerUUID()))((IEntityExtension)m).getPersistentData().putString("maid_ai_tools_last_team",reason+status(o,null));
        }
        root.remove(key);setDirty();if(notify){
            String report=o.contains("steps")?reason+"\n"+status(o,null):reason;
            if(server.getPlayerList().getPlayer(o.getUUID("owner"))!=null)notifyOwner(server,o,report);
            else {
                var reports=root.getCompound("ownerReports"); String owner=o.getUUID("owner").toString();
                var list=reports.getList(owner,Tag.TAG_STRING);list.add(StringTag.valueOf(report));reports.put(owner,list);root.put("ownerReports",reports);
            }
        }
    }
    private static String status(CompoundTag o,UUID only){
        StringBuilder out=new StringBuilder("目标：").append(o.getString("goal"));
        if(o.contains("timeout"))return out+"；正在等待 AI 分工。";
        for(var t:o.getList("deliveries",Tag.TAG_COMPOUND)){var g=(CompoundTag)t;out.append("\n入箱：").append(g.getString("label")).append("　");if(g.contains("unavailable"))out.append("未安排：").append(g.getString("unavailable"));else out.append(g.getInt("boxed")).append('/').append(g.getInt("count"));}
        for(var t:steps(o)){var s=(CompoundTag)t; UUID id=s.getUUID("member"); if(only!=null&&!only.equals(id))continue;
            String op=switch(s.getString("op")){case "plant"->"播种";case "harvest"->"收割";case "brew"->"炼药";case "mine"->"挖掘";case "smelt"->"烧炼";default->"合成";};
            String state=s.contains("blocked")?s.getString("blocked"):s.getInt("done")>=s.getInt("count")?"已完成":s.contains("running")?"执行中":"待执行";
            if(s.contains("wait"))state=s.getString("wait");
            if(s.getIntArray("needs").length>0)state+="，依赖步骤"+Arrays.toString(s.getIntArray("needs"));
            out.append("\n阶段").append(s.getInt("phase")).append(' ').append(o.getCompound("names").getString(id.toString())).append(' ').append(op).append(' ').append(s.getString("id")).append(' ').append(s.getInt("done")).append('/').append(s.getInt("count")).append("（").append(state).append("）");}
        return out.toString();
    }
    static String reply(EntityMaid m,String message){
        boolean query=message.matches("(?:你们|你|个人|自己|大家)?(?:的)?(?:协作|全队|团队|备货|任务|订单)?(?:的)?(?:进度|进展|做到哪了|怎么样了|做得怎么样|做了多少|分工|在做什么|完成了多少|完成了吗|做好了吗|还差多少|还剩多少|负责什么|什么情况)[？?。]?");
        boolean resume=message.matches("继续(?:协作|备货)"),cancel=message.matches("取消(?:协作|备货)");
        if(!query&&!resume&&!cancel)return null;
        var db=store(m.getServer()); var o=db.find(m.getUUID());
        if(o==null){String last=((IEntityExtension)m).getPersistentData().getString("maid_ai_tools_last_team");return query && !last.isEmpty() && message.matches(".*(?:协作|全队|团队).*" )?last:null;}
        if(!o.getUUID("owner").equals(m.getOwnerUUID()))return null;
        if(cancel){for(var t:steps(o)){var s=(CompoundTag)t;var worker=loaded(m.getServer(),s.getUUID("member")); if(worker==null)continue;UUID token=s.getUUID("token"); if(MiningManager.hasTeamStep(worker,token))MiningManager.stop(worker); if(SmeltManager.hasTeamStep(worker,token))SmeltManager.stop(worker); if(StationManager.hasTeamStep(worker,token))StationManager.stop(worker);} db.finish(m.getServer(),o.getString("key"),o,"已取消。",false);return "已取消协作。";}
        if(resume){for(var t:steps(o)){var step=(CompoundTag)t;if(!step.getBoolean("unsupported")){step.remove("blocked");step.remove("retries");}}db.setDirty();return "继续按剩余数量执行。";}
        var dest=TaskOutput.destination(m); if(dest!=null && box(m).equals(o.getCompound("box")))reserve(o,dest);
        return status(o,message.matches(".*(?:你|个人|自己).*")&&!message.matches(".*(?:全队|整体|整个|大家).*" )?m.getUUID():null);
    }
}
