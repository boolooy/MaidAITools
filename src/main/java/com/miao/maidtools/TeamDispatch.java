package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.tool.MineBlockTool;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A TLM conversation belongs to one maid, so her model can only start her own jobs. This is the
 * entry that lets that one model start, inspect or shrink work shared with the owner's other maids.
 */
public final class TeamDispatch {
    private static final int NEARBY_SQR = 16 * 16;

    private TeamDispatch() {
    }

    /** Names the model may pick from. Reads the registry only, so it is safe off the server thread. */
    public static String roster(EntityMaid maid) {
        var server = maid.getServer();
        UUID owner = maid.getOwnerUUID();
        if (server == null || owner == null) return "";
        return MaidRegistry.ofOwner(server, owner).stream().filter(info -> info.loaded() && !info.stored())
                .map(MaidRegistry.MaidInfo::name).distinct().collect(Collectors.joining("、"));
    }

    public static String run(EntityMaid caller, String action, String members, String blockId, int count, String goal) {
        if (!(caller.getOwner() instanceof ServerPlayer owner)) return "主人不在线，不能安排协作。";
        List<EntityMaid> owned = RemoteMaidChat.ownedMaids(owner);
        String kind = action == null ? "" : action.strip().toLowerCase(Locale.ROOT);
        String result = switch (kind) {
            case "mine" -> mine(caller, owner, owned, members, blockId, count);
            case "order" -> order(caller, owner, owned, members, goal);
            case "status" -> status(caller, owned);
            case "stop" -> stop(caller, owner, owned, members);
            default -> "action 只能是 mine、order、status 或 stop。";
        };
        MaidAiToolsMod.LOGGER.info("team_work caller={} action={} members={} block={} count={} goal={} result={}",
                caller.getUUID(), kind, members, blockId, count, goal, result);
        return result;
    }

    private static String names(List<EntityMaid> maids) {
        return maids.isEmpty() ? "无" : maids.stream().map(m -> m.getName().getString()).collect(Collectors.joining("、"));
    }

    /** @return an error for the model, or null once {@code out} holds the requested maids. */
    private static String resolve(EntityMaid caller, ServerPlayer owner, List<EntityMaid> owned, String raw,
            List<EntityMaid> out, boolean joinSingle) {
        String text = raw == null ? "" : raw.strip();
        if (text.isEmpty() || text.matches("(?i)all|全部|所有人?|大家|你们|全员")) {
            for (EntityMaid maid : owned) {
                if (maid.level() != caller.level()) continue;
                boolean nearOwner = owner.level() == maid.level() && maid.distanceToSqr(owner) <= NEARBY_SQR;
                if (maid == caller || nearOwner || maid.distanceToSqr(caller) <= NEARBY_SQR) out.add(maid);
            }
            return null;
        }
        for (String token : text.split("[,，、;；|]+")) {
            String name = token.strip();
            if (name.isEmpty()) continue;
            List<EntityMaid> hits;
            if (name.matches("我|自己|你|你自己|本人")) {
                hits = List.of(caller);
            } else {
                EntityMaid hit = VoiceOrders.unique(owned, name);
                hits = hit != null ? List.of(hit) : VoiceOrders.group(owner, owned, name);
            }
            if (hits.isEmpty()) return "没有认准「" + name + "」，未派单。可选的已加载女仆：" + names(owned);
            for (EntityMaid maid : hits) if (!out.contains(maid)) out.add(maid);
        }
        // "和新春一起" names only the partner: the maid being spoken to takes part as well.
        if (joinSingle && out.size() == 1 && out.getFirst() != caller) out.addFirst(caller);
        return null;
    }

    private static boolean hasNatural(EntityMaid maid, Block block, boolean anyLog) {
        if (!(maid.level() instanceof ServerLevel level)) return false;
        BlockPos center = maid.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-32, -24, -32), center.offset(32, 24, 32))) {
            if (!level.isLoaded(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if ((anyLog ? state.is(BlockTags.LOGS) : state.is(block))
                    && !PlacedBlockTracker.isPlayerPlaced(level.dimension(), pos)) return true;
        }
        return false;
    }

    private static String mine(EntityMaid caller, ServerPlayer owner, List<EntityMaid> owned, String members,
            String blockId, int count) {
        var crew = new ArrayList<EntityMaid>();
        String error = resolve(caller, owner, owned, members, crew, true);
        if (error != null) return error;
        if (crew.size() < 2) {
            return "协作至少要两位已加载的女仆，现在只认到：" + names(crew) + "。未派单；一个人做请用 mine_block。";
        }
        String id = blockId == null ? "" : blockId.strip().toLowerCase(Locale.ROOT);
        boolean anyLog = id.matches("#?(minecraft:)?(logs?|wood)");
        Block found = Blocks.OAK_LOG;
        if (anyLog) {
            id = "#minecraft:logs";
        } else {
            ResourceLocation key = ResourceLocation.tryParse(id);
            if (key == null || id.isEmpty()) return "方块 id 不合法：" + blockId + "。未派单。";
            found = BuiltInRegistries.BLOCK.get(key);
            if (found == Blocks.AIR) {
                String path = key.getPath();
                found = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(key.getNamespace(),
                        path.startsWith("raw_") ? path.substring(4) + "_ore" : path + "_ore"));
            }
            if (MineBlockTool.forbidden(found)) {
                return "找不到或不能挖这个方块：" + blockId + "。未派单；可先用 search_registry 查方块 id。";
            }
            id = BuiltInRegistries.BLOCK.getKey(found).toString();
        }
        Block block = found;
        if (crew.stream().noneMatch(maid -> hasNatural(maid, block, anyLog))) {
            return "各成员半径 32 格内都没有找到天然的 " + (anyLog ? "原木" : id) + "，未派单。";
        }
        var args = new ArrayList<>(List.of("协作挖掘", id, String.valueOf(Mth.clamp(count, 1, 256))));
        crew.forEach(maid -> args.add(maid.getName().getString()));
        return MiningManager.startTogether(crew, args.toArray(String[]::new));
    }

    private static String order(EntityMaid caller, ServerPlayer owner, List<EntityMaid> owned, String members,
            String goal) {
        if (goal == null || goal.isBlank()) return "请在 goal 里写清要交付的成品和数量，例如：16个煤炭，32根火把。未派单。";
        var crew = new ArrayList<EntityMaid>();
        String error = resolve(caller, owner, owned, members, crew, true);
        if (error != null) return error;
        if (crew.size() < 2) return "协作订单至少要两位已加载的女仆，现在只认到：" + names(crew) + "。未派单。";
        var args = new ArrayList<String>();
        args.add("协作备货");
        crew.forEach(maid -> args.add(maid.getName().getString()));
        args.add(goal.strip());
        return TeamOrder.start(owner, crew, args.toArray(String[]::new));
    }

    private static String status(EntityMaid caller, List<EntityMaid> owned) {
        var lines = new ArrayList<String>();
        for (EntityMaid maid : owned) {
            if (MiningManager.sharedDig(maid.getUUID())) {
                lines.add(maid.getName().getString() + "：" + MiningManager.describe(maid.getUUID()));
            }
        }
        String planned = TeamOrder.reply(caller, "全队进度");
        if (planned != null) lines.add(planned);
        return lines.isEmpty() ? "现在没有进行中的协作任务。" : String.join("\n", lines);
    }

    private static String stop(EntityMaid caller, ServerPlayer owner, List<EntityMaid> owned, String members) {
        boolean everyone = members == null || members.isBlank();
        var targets = new ArrayList<EntityMaid>();
        if (everyone) {
            targets.addAll(owned);
        } else {
            String error = resolve(caller, owner, owned, members, targets, false);
            if (error != null) return error;
        }
        var stopped = new ArrayList<EntityMaid>();
        for (EntityMaid maid : targets) if (MiningManager.stopShared(maid)) stopped.add(maid);
        String planned = everyone && TeamOrder.active(caller) ? TeamOrder.reply(caller, "取消协作") : null;
        if (stopped.isEmpty() && planned == null) {
            return everyone ? "现在没有进行中的协作任务。"
                    : names(targets) + "没有在做协作挖掘。规划订单里的成员不能单独撤回，只能整单取消（members 留空）。";
        }
        var out = new StringBuilder();
        if (!stopped.isEmpty()) {
            var left = owned.stream().filter(maid -> MiningManager.sharedDig(maid.getUUID())).toList();
            out.append(names(stopped)).append("已退出协作挖掘");
            if (left.isEmpty()) out.append("。");
            else out.append("；").append(names(left)).append("继续，").append(MiningManager.describe(left.getFirst().getUUID()));
        }
        if (planned != null) out.append(out.isEmpty() ? "" : " ").append(planned);
        return out.toString();
    }
}
