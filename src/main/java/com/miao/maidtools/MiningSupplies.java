package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** A box-stock order. World inventories, rather than tool replies, determine the next step. */
public final class MiningSupplies {
    static final String KEY = "maid_ai_tools_mining_supplies";
    private static final String LAST = KEY + "_last";
    private static final Item PICK = Items.IRON_PICKAXE, TORCH = Items.TORCH, IRON = Items.IRON_INGOT;
    private static final Item RAW = Items.RAW_IRON, COAL = Items.COAL, STICK = Items.STICK;

    private MiningSupplies() {}
    private static CompoundTag data(EntityMaid m) { return ((IEntityExtension)m).getPersistentData(); }
    public static boolean active(EntityMaid m) { return data(m).contains(KEY); }
    public static String halveTorches(EntityMaid m) {
        return command(m,"edit",-1,(data(m).getCompound(KEY).getInt("t")+1)/2,"keep");
    }

    public static String command(EntityMaid m, String action, int picks, int torches, String wood) {
        if (TeamSupplies.assignedMiner(m)) return "我是协作矿工；请向工匠查看、修改或取消备货。";
        CompoundTag data = data(m), order = data.getCompound(KEY);
        if (action.equals("status")) return status(m);
        if (action.equals("cancel")) return cancel(m) ? "备货委托已取消，已做好的物品保留。" : "没有进行中的备货委托。";
        if (action.equals("resume")) {
            if (!active(m)) return "没有进行中的备货委托。";
            order.remove("blocked");
            TeamSupplies.resetDecision(order);
            order.remove("note");
            return "会重新盘点并尝试继续备货。";
        }
        boolean edit = action.equals("edit");
        if (!edit && !action.equals("stock") && !action.equals("extra")) return "不支持的备货操作。";
        if (edit != active(m)) return edit ? "还没有委托可以修改。" : "已有备货委托，要改数量请用 edit。";
        if (order.hasUUID("miner") && wood.equals("maid")) return "双人备货的木料由主人提供。";
        if (!edit && BusyRegistry.isBusy(m.getUUID())) return "手头还有别的任务，尚未接单。";
        if (!edit) {
            String shortage = MaidHealing.shortage(m);
            if (shortage != null) return "尚未接单。" + shortage;
        }
        if (picks < -1 || picks > 16 || torches < -1 || torches > 256 || !List.of("keep", "owner", "maid").contains(wood)) return "数量或分工无效（铁镐最多16，火把最多256）。";
        if (!TaskOutput.bound(m)) return "这张委托需要成品箱，请先绑定。";
        IItemHandler box = TaskOutput.destination(m);
        if (box == null) return "成品箱未加载或已被替换，无法盘点。";
        int p = picks < 0 ? order.getInt("p") : picks, t = torches < 0 ? order.getInt("t") : torches;
        if (p + t == 0) return "请指定需要的铁镐或火把数量。";
        if (edit && (p < order.getInt("p") || t < order.getInt("t") || wood.equals("owner") && order.getString("child").equals("wood"))) {
            if (!order.getString("child").isEmpty() && !order.getString("child").equals("smelt")) {
                MiningManager.stop(m);
                order.remove("child");
            }
        }
        if (!edit) {
            boolean extra = action.equals("extra");
            order.putInt("baseP", extra ? count(box, PICK) : 0);
            order.putInt("baseT", extra ? count(box, TORCH) : 0);
        }
        order.putInt("p", p);
        if (edit) TeamSupplies.resetDecision(order);
        order.putInt("t", t);
        if (!wood.equals("keep")) order.putBoolean("ownerWood", wood.equals("owner"));
        order.remove("blocked");
        order.remove("note");
        data.put(KEY, order);
        return (edit ? "已修改。" : "已接单。") + status(m);
    }

    public static boolean cancel(EntityMaid m) {
        if (!active(m)) return false;
        String child = data(m).getCompound(KEY).getString("child");
        TeamSupplies.release(m, data(m).getCompound(KEY));
        data(m).remove(KEY);
        if (child.equals("smelt")) SmeltManager.stop(m);
        else if (!child.isEmpty()) MiningManager.stop(m);
        return true;
    }

    public static String status(EntityMaid m) {
        if (!active(m)) return data(m).contains(LAST) ? "上次备货：" + data(m).getString(LAST) : "没有备货委托。";
        var order = data(m).getCompound(KEY);
        var box = TaskOutput.destination(m);
        return "委托数量：铁镐 " + order.getInt("p") + "，火把 " + order.getInt("t") + "；成品箱目标：铁镐 " + goal(order,"p","baseP") + "，火把 " + goal(order,"t","baseT")
                + (box == null ? "；暂时无法盘点" : "；箱内实有 " + count(box,PICK) + " 把、" + count(box,TORCH) + " 根")
                + (order.getBoolean("ownerWood") ? "；木料由主人提供" : "；缺木料时由我采集") + "。" + TeamSupplies.status(order)
                + (order.hasUUID("miner") ? "工匠" + m.getName().getString() + "：" : "") + order.getString("note");
    }

    private static int goal(CompoundTag o, String qty, String base) {
        return o.getInt(qty) == 0 ? 0 : o.getInt(qty) + o.getInt(base);
    }
    private static int count(IItemHandler inv, Item item) {
        int n = 0;
        for (int i=0; i<inv.getSlots(); i++) if (inv.getStackInSlot(i).is(item)) n += inv.getStackInSlot(i).getCount();
        return n;
    }
    private static void note(EntityMaid m, CompoundTag o, String msg) {
        if (!msg.equals(o.getString("note")) && TaskStatus.askOwner(m,msg)) o.putString("note", msg);
    }

    public static void tick(EntityMaid m) {
        if (!active(m) || m.getOwnerUUID() == null) return;
        var o = data(m).getCompound(KEY);
        if (!o.hasUUID("miner") && (BusyRegistry.isBusy(m.getUUID()) || FoodVisit.away(m.getUUID()))) return;
        if (!TaskOutput.bound(m)) { cancel(m); return; }
        IItemHandler box = TaskOutput.destination(m), bag = MaidInventory.carried(m);
        if (box == null) { o.putString("note","等成品箱重新加载，我再继续盘点。"); return; }
        int p = Math.max(0, goal(o,"p","baseP") - count(box,PICK));
        int t = Math.max(0, goal(o,"t","baseT") - count(box,TORCH));
        if (p+t == 0) {
            String receipt = "备货完成，已核对箱内有铁镐 " + count(box,PICK) + " 把、火把 " + count(box,TORCH) + " 根。";
            cancel(m); data(m).putString(LAST, receipt); return;
        }
        Stock stock = new Stock(bag,box);
        boolean team = o.hasUUID("miner");
        if (team) {
            int ironNeeded = Math.max(0, 3*p-stock.total(IRON));
            boolean firing = BusyRegistry.SMELT.equals(BusyRegistry.current(m.getUUID()));
            TeamSupplies.tick(m,o,firing ? 0 : Math.max(0,ironNeeded-stock.total(RAW)),
                    Math.max(0,(t+3)/4+(firing ? 0 : (ironNeeded+7)/8)-stock.total(COAL)-stock.total(Items.CHARCOAL)),p,t);
            if ((p == 0 || t == 0) && helpCraft(m,o,box,p,t)) {
                p = Math.max(0,goal(o,"p","baseP") - count(box,PICK));
                t = Math.max(0,goal(o,"t","baseT") - count(box,TORCH));
                if (p+t == 0) return;
            }
        }
        if (BusyRegistry.isBusy(m.getUUID()) || FoodVisit.away(m.getUUID())) return;
        String shortage = MaidHealing.shortage(m);
        if (shortage != null) { o.putString("note",shortage); return; }
        String child = o.getString("child");
        if (!child.isEmpty()) {
            Item expected = switch(child) { case "iron" -> RAW; case "coal" -> COAL; case "wood" -> Items.OAK_LOG; default -> IRON; };
            if (count(box,expected)+count(bag,expected) <= o.getInt("before")) o.putString("blocked", child);
            o.remove("child");
        }
        int iron = stock.total(IRON), sticks = stock.total(STICK);
        Item fuel = stock.total(COAL)>0 ? COAL : Items.CHARCOAL;
        int coal = stock.total(fuel);
        int sticksNeeded = 2*p + (t+3)/4;
        String stage;
        if (p>0 && iron>=3 && sticks>=2) { craft(m,o,stock,PICK, IRON,IRON,IRON,null,STICK,null,null,STICK,null); return; }
        if (t>0 && coal>0 && sticks>0 && !(team && p>0 && iron<3*p && coal==1)) { craft(m,o,stock,TORCH, fuel,STICK); return; }
        if (p>0 && iron<3*p) {
            int raw = stock.total(RAW);
            if (raw == 0) stage = "iron";
            else if (coal == 0) stage = "coal";
            else {
                stage = "smelt";
                if (blocked(m,o,stage)) return;
                int batch = Math.min(64, Math.min(raw, p*3-iron));
                bring(box,bag,RAW,batch);
                bring(box,bag,fuel,Math.max(1,(batch+7)/8));
                if (count(bag,RAW)==0 || count(bag,fuel)==0) { note(m,o,"背包放不下烧炼用的原料或燃料了。"); return; }
                begin(m,o,stage,iron,SmeltManager.start(m,RAW,Math.min(batch,count(bag,RAW)),16)); return;
            }
        } else if (t>0 && coal==0) stage="coal";
        else {
            if (prepareSticks(m,o,stock)) return;
            if (o.getBoolean("ownerWood")) { note(m,o,"轮到你啦！把原木、同种木板或木棍放进成品箱，我会接着做。"); return; }
            stage="wood";
        }
        if (team) {
            if (sticks < sticksNeeded && prepareSticks(m,o,stock)) return;
            if (sticks < sticksNeeded) note(m,o,"还缺木料，请把原木、木板或木棍放入成品箱，我可以先备木棍。");
            else o.putString("note", "木棍已备齐，正在等" + (stage.equals("iron") ? "粗铁" : "煤") + "入箱。");
            return;
        }
        if (blocked(m,o,stage)) return;
        boolean ore = stage.equals("iron"), wood = stage.equals("wood");
        Item expected = ore ? RAW : wood ? Items.OAK_LOG : COAL;
        int wanted = ore ? 3*p-iron : wood ? 1 : Math.max(1,(t+3)/4 + (p*3+7)/8);
        String error = MiningManager.start(m,ore ? Blocks.IRON_ORE : wood ? Blocks.OAK_LOG : Blocks.COAL_ORE,32,wanted,false);
        begin(m,o,stage,stock.total(expected),error);
    }

    private static boolean helpCraft(EntityMaid crafter, CompoundTag order, IItemHandler box, int picks, int torches) {
        var level = (net.minecraft.server.level.ServerLevel)crafter.level();
        if (!(level.getEntity(order.getUUID("miner")) instanceof EntityMaid miner) || !miner.isAlive()
                || !java.util.Objects.equals(miner.getOwnerUUID(),crafter.getOwnerUUID()) || !TeamSupplies.assignedTo(miner,order)
                || BusyRegistry.isBusy(miner.getUUID()) || FoodVisit.away(miner.getUUID()) || TaskOutput.awaitingDelivery(miner)
                || !data(miner).getCompound(TaskOutput.BOX).equals(data(crafter).getCompound(TaskOutput.BOX))) return false;
        Stock stock = new Stock(MaidInventory.carried(miner),box);
        Item fuel = stock.total(COAL)>0 ? COAL : Items.CHARCOAL;
        Item product = picks>0 ? PICK : TORCH;
        if (stock.total(STICK)<(picks>0 ? 2 : 1) || (picks>0 ? stock.total(IRON)<3 : stock.total(fuel)==0)) return false;
        if (MaidHealing.refuseReason(miner)!=null || MaidHealing.shortage(miner)!=null) return false;
        int before = count(box,product);
        if (picks>0) craft(miner,order,stock,PICK,IRON,IRON,IRON,null,STICK,null,null,STICK,null);
        else craft(miner,order,stock,TORCH,fuel,STICK);
        if (count(box,product)<=before) return false;
        order.putString("mineState","协助制作"+product.getDescription().getString());
        return true;
    }

    private static boolean prepareSticks(EntityMaid m, CompoundTag o, Stock stock) {
        Item plank = stock.first(s -> s.is(ItemTags.PLANKS));
        if (plank != null) {
            Item second = stock.total(plank)>=2 ? plank : stock.first(s -> s.is(ItemTags.PLANKS) && !s.is(plank));
            if (second != null) { craft(m,o,stock,STICK,plank,second); return true; }
        }
        Item log = stock.first(s -> s.is(ItemTags.LOGS));
        if (log == null) return false;
        craft(m,o,stock,null,log);
        return true;
    }

    private static boolean blocked(EntityMaid m, CompoundTag o, String stage) {
        if (!stage.equals(o.getString("blocked"))) return false;
        String reason = o.getString("blockReason");
        note(m,o,reason.isEmpty() ? "上一步没有取得进展。可以补材料到箱里，或带我换个地方后说“继续备货”。" : reason); return true;
    }
    private static void begin(EntityMaid m, CompoundTag o,String stage,int before,String error) {
        if (error != null) {
            o.putString("blocked",stage);
            o.putString("blockReason",error+" 准备好后可以说“继续备货”。");
            blocked(m,o,stage);
            return;
        }
        o.remove("blockReason");
        o.putString("child",stage); o.putInt("before",before);
        o.putString("note",switch(stage) {case "iron" -> "我去找铁矿。"; case "coal" -> "我去找煤。"; case "wood" -> "我去找橡木。"; default -> "原料齐了，我来烧铁。";});
    }
    private static void bring(IItemHandler box,IItemHandler bag,Item item,int wanted) {
        int need=wanted-count(bag,item);
        for(int i=0;i<box.getSlots() && need>0;i++) {
            if(!box.getStackInSlot(i).is(item)) continue;
            var preview=box.extractItem(i,need,true);
            int fits=preview.getCount()-ItemHandlerHelper.insertItemStacked(bag,preview,true).getCount();
            if(fits>0) { ItemHandlerHelper.insertItemStacked(bag,box.extractItem(i,fits,false),false); need-=fits; }
        }
    }

    private record Stock(IItemHandler bag,IItemHandler box) {
        int total(Item item) { return count(bag,item)+count(box,item); }
        Item first(Predicate<ItemStack> test) {
            for(var inv: List.of(bag,box)) for(int i=0;i<inv.getSlots();i++) if(test.test(inv.getStackInSlot(i))) return inv.getStackInSlot(i).getItem();
            return null;
        }
    }
    private record Source(IItemHandler inv,int slot) {}
    /** Resolve the actual pack recipe and reserve distinct inputs before touching either inventory. */
    private static void craft(EntityMaid m,CompoundTag o,Stock stock,Item expected,Item... pattern) {
        var grid = new ArrayList<ItemStack>();
        var used = new java.util.LinkedHashMap<Source,Integer>();
        for (Item item:pattern) {
            if (item==null) { grid.add(ItemStack.EMPTY); continue; }
            Source chosen=null;
            for(var inv:List.of(stock.bag,stock.box)) {
                for(int i=0;i<inv.getSlots();i++) {
                    Source source=new Source(inv,i); var stack=inv.getStackInSlot(i);
                    if(stack.is(item) && stack.getCount()>used.getOrDefault(source,0)) { chosen=source; break; }
                }
                if(chosen!=null) break;
            }
            if(chosen==null) return;
            used.merge(chosen,1,Integer::sum);
            grid.add(chosen.inv.getStackInSlot(chosen.slot).copyWithCount(1));
        }
        var input=CraftingInput.of(pattern.length==9 ? 3 : 1,pattern.length==9 ? 3 : pattern.length,grid);
        var recipe=m.level().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,m.level());
        ItemStack result=recipe.map(r->r.value().assemble(input,m.registryAccess())).orElse(ItemStack.EMPTY);
        if(result.isEmpty() || !(expected==null ? result.is(ItemTags.PLANKS) : result.is(expected))) {
            note(m,o,"整合包里的配方不匹配，暂时做不了这一步。请补充对应成品或中间材料。"); return;
        }
        if(!ItemHandlerHelper.insertItemStacked(stock.box,result.copy(),true).isEmpty()) { note(m,o,"箱子装不下下一批产物了，我等你腾个位置。"); return; }
        var remains=recipe.get().value().getRemainingItems(input);
        used.forEach((s,n)->s.inv.extractItem(s.slot,n,false));
        TaskOutput.give(m,result);
        for(var stack:remains) TaskOutput.give(m,stack);
        MaidHealing.worked(m); o.putString("note","材料齐了，正在制作"+result.getHoverName().getString()+"。");
    }
}
