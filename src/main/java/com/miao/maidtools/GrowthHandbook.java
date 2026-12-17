package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.client.ClientHandbook;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Server-side read-only projection of a maid's real journal for the growth handbook screen.
 * The client receives display strings only; it never evaluates formulas or changes game state.
 */
final class GrowthHandbook {
    private GrowthHandbook() {}

    static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(HandbookOpen.TYPE, HandbookOpen.CODEC, GrowthHandbook::onOpen);
        event.registrar("1").playToServer(HandbookRequest.TYPE, HandbookRequest.CODEC, GrowthHandbook::onRequest);
    }

    private static void onOpen(HandbookOpen packet, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT) ClientHandbook.open(packet.data());
        });
    }

    private static void onRequest(HandbookRequest packet, net.neoforged.neoforge.network.handling.IPayloadContext ctx) {
        if (ctx.player() instanceof ServerPlayer player) {
            player.server.execute(() -> answer(player, packet));
        }
    }

    private static void answer(ServerPlayer player, HandbookRequest request) {
        EntityMaid maid = null;
        List<EntityMaid> loaded = loadedOwned(player);
        if (request.direction() != 0) {
            if (loaded.isEmpty()) { player.sendSystemMessage(net.minecraft.network.chat.Component.literal("没有已加载的女仆，无法切换手账。")); return; }
            loaded.sort(Comparator.comparing((EntityMaid m) -> m.getName().getString()).thenComparing(m -> m.getUUID().toString()));
            int current = -1;
            for (int i = 0; i < loaded.size(); i++) if (loaded.get(i).getUUID().equals(request.maid())) { current = i; break; }
            int index = current < 0 ? (request.direction() > 0 ? 0 : loaded.size() - 1) : Math.floorMod(current + request.direction(), loaded.size());
            maid = loaded.get(index);
        } else if (request.maid() != null) {
            maid = MaidRegistry.liveEntity(player.server, request.maid());
        }
        if (maid == null || !maid.isOwnedBy(player) || !maid.isAlive() || maid.isRemoved()) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("找不到这本手账对应的女仆（她可能未加载或已不在你身边）。"));
            return;
        }
        PacketDistributor.sendToPlayer(player, new HandbookOpen(build(player.server, player, maid)));
    }

    private static List<EntityMaid> loadedOwned(ServerPlayer player) {
        var out = new ArrayList<EntityMaid>();
        for (var level : player.server.getAllLevels()) {
            for (var maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), m -> m.isOwnedBy(player) && m.isAlive() && !m.isRemoved()))
                out.add(maid);
        }
        return out;
    }

    static String open(ServerPlayer player, EntityMaid maid) {
        if (maid == null || !maid.isOwnedBy(player)) return "请指定唯一的女仆，例如 ---手账 大正。";
        if (!MaidConfig.LIFE_MEMORY.get()) return "生活记忆已关闭，无法打开成长手账。";
        PacketDistributor.sendToPlayer(player, new HandbookOpen(build(player.server, player, maid)));
        return "已打开 " + maid.getName().getString() + " 的成长手账。";
    }

    private static void addBlock(ListTag blocks, String title, String body, String tone) {
        var b = new CompoundTag();
        b.putString("title", title == null ? "" : title);
        b.putString("body", body == null ? "" : body);
        b.putString("tone", tone == null ? "neutral" : tone);
        blocks.add(b);
    }

    private static void addTab(ListTag tabs, String label, ListTag blocks) {
        var tab = new CompoundTag();
        tab.putString("label", label);
        tab.put("blocks", blocks);
        tabs.add(tab);
    }

    private static String sign(int n) { return n > 0 ? "+" + n : String.valueOf(n); }

    private static Collection<CompoundTag> copies(CompoundTag book, String key) {
        var list = book.getList(key, Tag.TAG_COMPOUND);
        var out = new ArrayList<CompoundTag>();
        for (int i = 0; i < list.size(); i++) out.add(list.getCompound(i).copy());
        return out;
    }

    static CompoundTag build(MinecraftServer server, ServerPlayer player, EntityMaid m) {
        var book = LifeJournal.root(m, true);
        if (book == null) book = new CompoundTag();
        long now = m.level().getGameTime();
        long today = Math.floorDiv(m.level().getDayTime(), 24000L);
        UUID id = m.getUUID();

        var out = new CompoundTag();
        out.putString("id", id.toString());
        out.putString("name", m.getName().getString());
        out.putString("subtitle", "世界第" + (today + 1) + "天 · 她正在慢慢成为自己");
        out.putLong("generated", now);
        var tabs = new ListTag();

        // 1. Overview ------------------------------------------------------------
        var blocks = new ListTag();
        String doing = TaskStatus.describe(id);
        if (doing == null) doing = m.isMaidInSittingPose() ? "坐着休息" : "空闲（跟随或待命）";
        String near = "主人不在身边";
        if (m.getOwner() instanceof ServerPlayer owner && owner.level() == m.level())
            near = m.distanceToSqr(owner) <= 144 ? "主人就在附近" : "主人在同维度较远处";
        addBlock(blocks, "此刻的她",
                "心情：" + LifeGrowth.mood(book, now) + "\n"
                        + "正在做：" + doing + "\n"
                        + "饱食：" + Math.clamp(m.getHunger(), 0, 100) + "% · 生命：" + Math.round(m.getHealth()) + "/" + Math.round(m.getMaxHealth()) + "\n"
                        + near, "neutral");
        String itemWish = GrowthRecord.describe(book, now);
        String reflectionWish = book.getLong("wishUntil") > now ? book.getString("wishText") : "";
        String returnWish = book.getLong("returnGiftAt") > now ? "想给主人留一份口粮（记着主人送的" + book.getString("returnGiftName") + "）" : "";
        addBlock(blocks, "心里的愿望",
                "今天想做的：" + (reflectionWish.isBlank() ? "暂时没有，只想安静陪着你" : reflectionWish) + "\n"
                        + "物品心愿：" + (itemWish.isBlank() ? "暂时没有" : itemWish + "（只会表达，不会自己拿）")
                        + (returnWish.isBlank() ? "" : "\n回礼心愿：" + returnWish), "note");
        addBlock(blocks, "成长轨迹",
                JournalEntries.tendency(book) + "。\n"
                        + "探索 " + book.getInt("explore") + " 次 · 照顾 " + book.getInt("care") + " 次 · 合作与大委托 " + book.getInt("team") + " 次\n"
                        + LifeGrowth.period(book), "neutral");
        var recentChanges = GrowthChanges.recent(book, 4);
        if (recentChanges.isEmpty()) {
            addBlock(blocks, "最近的变化", "还没有变化记录。实际经历进食、赠礼、工作、相处或冒险后，她为什么改变会写在这里。", "note");
        } else {
            for (var c : recentChanges)
                addBlock(blocks, c.getString("domain") + " · " + c.getString("subject"),
                        c.getString("change") + "　" + GrowthChanges.ago(now, c.getLong("at"))
                                + (c.getString("reason").isBlank() ? "" : "\n原因：" + c.getString("reason")), c.getString("tone"));
        }
        addTab(tabs, "概览", blocks);

        // 2. Tastes --------------------------------------------------------------
        blocks = new ListTag();
        var interests = book.getCompound("interests");
        var tasteKeys = new ArrayList<>(interests.getAllKeys());
        tasteKeys.sort(Comparator.comparingInt((String k) -> -Math.abs(interests.getCompound(k).getInt("value"))).thenComparing(k -> k));
        int tasteCount = 0;
        for (var key : tasteKeys) {
            var v = interests.getCompound(key);
            int value = v.getInt("value");
            if (value == 0) continue;
            String[] prefix = key.split(":", 2);
            String kind = prefix.length > 0 && !prefix[0].matches("[0-9a-f\\-]{20,}") ? prefix[0] : "经历";
            String label = v.getString("label").isBlank() ? key : v.getString("label");
            addBlock(blocks, (value > 0 ? "喜欢 · " : "不喜欢 · ") + label,
                    "倾向 " + sign(value) + "（" + kind + "）\n最近原因：" + v.getString("reason")
                            + (v.contains("at") ? " · " + GrowthChanges.ago(now, v.getLong("at")) : ""), value > 0 ? "good" : "bad");
            if (++tasteCount >= 12) break;
        }
        if (tasteCount == 0) addBlock(blocks, "还没有具体喜恶", "她还没有通过实际进食、使用、携带、工作或共同活动了解自己的偏好。", "note");
        addBlock(blocks, "喜恶怎样影响她",
                "普通进食会慢慢形成个人口味，连续吃同一种会暂时吃腻；危急时被食物救急可能扭转喜恶。喜欢的食物影响自动进食选择，恢复量最多±15%（危急不减益）；挖掘与采集的实际进度会同时参考工作喜好与熟练，最高约+18%。", "neutral");
        addTab(tabs, "喜恶", blocks);

        // 3. Careers -------------------------------------------------------------
        blocks = new ListTag();
        var practice = book.getCompound("practice");
        var jobs = new ArrayList<>(practice.getAllKeys());
        jobs.sort(Comparator.comparingInt((String k) -> -practice.getCompound(k).getInt("units")).thenComparing(k -> k));
        int jobCount = 0;
        for (var job : jobs) {
            var rec = practice.getCompound(job);
            int skill = GrowthRecord.skill(book, job);
            int interest = Interests.score(book, id, "工作:" + job);
            boolean learned = interests.contains("工作:" + job);
            boolean speedsUp = job.equals(BusyRegistry.MINING) || job.equals(BusyRegistry.COLLECT);
            String speed = speedsUp ? "挖掘/采集进度加成约 " + String.format(Locale.ROOT, "+%.1f%%", (interest * .001 + skill * .0008) * 100)
                    : "目前记录实绩与倾向，不虚构工作加速";
            addBlock(blocks, job + " · 熟练 " + skill,
                    "工作喜好 " + sign(interest) + (learned ? "" : "（初始倾向）") + " · 累计实绩 " + rec.getInt("units")
                            + (rec.getInt("daily") > 0 ? "（今日 " + rec.getInt("daily") + "）" : "") + "\n" + speed,
                    interest >= 10 ? "good" : interest <= -10 ? "bad" : "neutral");
            if (++jobCount >= 8) break;
        }
        if (jobCount == 0) addBlock(blocks, "还没有可核实的工作成果", "实际完成挖掘、采集、合成、农耕、烧炼或钓鱼后会留下职业记录。", "note");
        addBlock(blocks, "熟练与喜好分开计算",
                "只有实际产出才累计熟练（每项每日上限64），仅仅喜欢或接单不会增加。熟练与工作喜好互相独立：可以很擅长一项工作却并不喜欢它，也可能喜欢却还不熟练。", "neutral");
        addTab(tabs, "职业", blocks);

        // 4. Relationships -------------------------------------------------------
        blocks = new ListTag();
        var bond = book.getCompound("ownerBond");
        if (bond.isEmpty()) {
            addBlock(blocks, "对主人", "还没有足够的相处记录。赠礼、带路、重逢、表扬、关心与实际伤害都会留下变化。", "note");
        } else {
            addBlock(blocks, "对主人",
                    "亲近 " + sign(bond.getInt("亲近")) + " · 信任 " + sign(bond.getInt("信任"))
                            + " · 默契 " + sign(bond.getInt("默契")) + " · 关怀 " + sign(bond.getInt("关怀")) + "\n"
                            + "最近一次：" + (bond.getString("last").isBlank() ? "尚无" : bond.getString("last")), "good");
        }
        addBlock(blocks, "独立于原版好感",
                "这些数值来自实际事件，不会直接改动原版好感，也不会凭一句模型台词替你推断感情。", "neutral");
        var names = new HashMap<UUID, String>();
        for (var info : MaidRegistry.ofOwner(server, player.getUUID())) names.put(info.id(), info.name());
        var pairs = CompanionBonds.related(server, player.getUUID(), id, names);
        int pairCount = 0;
        for (var pair : pairs) {
            String peer = pair.getString("peerName");
            String self = SocialLedger.describe(pair.getCompound("self"), now);
            String other = SocialLedger.describe(pair.getCompound("other"), now);
            addBlock(blocks, "与" + peer + " · " + pair.getString("stage") + " " + pair.getInt("points") + "/100",
                    "我对她：" + self + "\n她对我：" + other + "\n一起：闲聊 " + pair.getLong("CHAT") + " · 关心 " + pair.getLong("CARE")
                            + " · 分食 " + pair.getLong("MEAL") + " · 共同挖掘 " + pair.getLong("WORK"), "good");
            if (++pairCount >= 6) break;
        }
        if (pairCount == 0) addBlock(blocks, "同伴关系", "还没有同伴记录。两位女仆实际聊天、关心、分食或共同完成挖掘后，双向关系会出现在这里。", "note");
        addTab(tabs, "关系", blocks);

        // 5. Memories ------------------------------------------------------------
        blocks = new ListTag();
        var treasured = new ArrayList<>(copies(book, "treasured"));
        treasured.sort(Comparator.comparingInt((CompoundTag e) -> -e.getInt("importance")).thenComparingLong((CompoundTag e) -> -e.getLong("time")));
        int memoryCount = 0;
        var shownMemory = new HashSet<String>();
        for (var e : treasured) {
            addBlock(blocks, "重要度 " + e.getInt("importance") + " · " + GrowthChanges.ago(now, e.getLong("time")) + " · " + e.getString("kind"),
                    LifeJournal.describeEvent(e), "note");
            shownMemory.add(e.getString("kind") + "|" + e.getLong("time") + "|" + (e.hasUUID("who") ? e.getUUID("who") : ""));
            if (++memoryCount >= 8) break;
        }
        if (memoryCount == 0) addBlock(blocks, "还没有珍藏", "重要度较高的真实经历会进入珍藏，最多保留24条；被反复讨论不会改写事件本身。", "note");
        var events = new ArrayList<>(copies(book, "events"));
        events.sort(Comparator.comparingLong((CompoundTag e) -> -e.getLong("time")));
        int recentCount = 0;
        for (var e : events) {
            if (shownMemory.contains(e.getString("kind") + "|" + e.getLong("time") + "|" + (e.hasUUID("who") ? e.getUUID("who") : ""))) continue;
            addBlock(blocks, "近事 · " + GrowthChanges.ago(now, e.getLong("time")) + " · " + e.getString("kind"),
                    LifeJournal.describeEvent(e), "neutral");
            if (++recentCount >= 8) break;
        }
        if (recentCount == 0) addBlock(blocks, "最近记得的事", "还没有可显示的个人经历。", "note");
        addTab(tabs, "记忆", blocks);

        // 6. Recent days ---------------------------------------------------------
        blocks = new ListTag();
        var pages = book.getList("pages", Tag.TAG_COMPOUND);
        int pageCount = 0;
        for (int i = pages.size() - 1; i >= 0 && pageCount < 3; i--) {
            var page = pages.getCompound(i);
            long day = page.getLong("day");
            var facts = new TreeSet<>(page.getCompound("facts").getAllKeys());
            var factParts = new ArrayList<String>();
            for (var key : facts) factParts.add(key + "×" + page.getCompound("facts").getInt(key));
            String body = (factParts.isEmpty() ? "这一天没有记录具体事件" : "经历：" + String.join("、", factParts))
                    + (page.contains("focus") ? "\n回想「" + page.getString("focus") + "」时，她感到" + page.getString("feeling")
                    : "\n当时心情：" + page.getString("mood"))
                    + (page.contains("wishText") ? "\n那时的心愿：" + page.getString("wishText") : "");
            addBlock(blocks, day == today ? "今天" : "世界第" + (day + 1) + "天", body, "neutral");
            pageCount++;
        }
        if (pageCount == 0) addBlock(blocks, "日记", "还没有结束一天可以回顾。现实时间过去一个游戏日后，她会写下一页事实与心情。", "note");
        String wishLine = reflectionWish.isBlank() ? "此刻没有反思愿望。" : "今天的心愿：" + reflectionWish + "。";
        addBlock(blocks, "反思与心愿", wishLine + "\n跨日重复：" + LifeGrowth.period(book), "note");
        String notes = OwnerNotes.summary(book, today, true);
        addBlock(blocks, "她记住的相处偏好", notes.isBlank() ? "尚无。可以直接对她说‘以后叫我……’‘记住我喜欢……’或‘工作的时候安静一点’。" : notes, "neutral");
        addBlock(blocks, "最近的互动反馈", LifeGrowth.report(book, now), "neutral");
        // Promises: open promises, keepsakes and recent results, all program text (no model lines).
        for (String[] promiseBlock : com.miao.maidtools.promise.PromiseHandbook.blocks(book, now, (category, value) -> switch (category) {
            case GO_PLACE -> {
                String site = com.miao.maidtools.PromiseBridge.siteLabel(m, player, value);
                yield site.isEmpty() ? "那个地方" : site;
            }
            case GIVE_ITEM -> {
                String item = com.miao.maidtools.PromiseBridge.itemName(value);
                yield item.isEmpty() ? value : item;
            }
            default -> "";
        })) addBlock(blocks, promiseBlock[0], promiseBlock[1], promiseBlock[2]);
        addTab(tabs, "近况", blocks);

        // 7. Change ledger -------------------------------------------------------
        blocks = new ListTag();
        var changes = GrowthChanges.recent(book, GrowthChanges.LIMIT);
        for (var c : changes) {
            addBlock(blocks, GrowthChanges.ago(now, c.getLong("at")) + " · " + c.getString("domain") + " · " + c.getString("subject"),
                    c.getString("change") + (c.getString("reason").isBlank() ? "" : "\n原因：" + c.getString("reason")), c.getString("tone"));
        }
        if (changes.isEmpty()) addBlock(blocks, "还没有变化记录", "这里会按时间列出每次喜恶、关系、性格、职业熟练、心愿与珍藏的变化及原因。手账只显示开始记录之后发生的事，不补造历史。", "note");
        addBlock(blocks, "记录边界",
                "只记录程序核实的实际事件，最多保留 " + GrowthChanges.LIMIT + " 条；同一分钟内相似的小幅变化会合并。模型生成的话语不会当成长证据。", "neutral");
        addTab(tabs, "变化", blocks);

        out.put("tabs", tabs);
        return out;
    }
}
