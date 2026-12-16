package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.BusyRegistry;
import com.miao.maidtools.DropQuery;
import com.miao.maidtools.MaidHealing;
import com.miao.maidtools.MiningManager;
import com.miao.maidtools.PlacedBlockTracker;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * mine_block: validate the request, start a background mining job, and answer immediately.
 *
 * The tool call must not stay open for seconds: a long pending tool call left orphaned
 * "role: tool" entries in TLM's chat history, and DeepSeek then rejects every later request
 * with "Messages with role 'tool' must be a response to a preceding message with 'tool_calls'".
 */
public class MineBlockTool implements WorkTool<MineBlockTool.Args> {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final String LAST_REQUEST = "maid_ai_tools_last_mine_request";
    private static final Set<Block> BLACKLIST = Set.of(
            Blocks.BEDROCK,
            Blocks.BARRIER,
            Blocks.COMMAND_BLOCK,
            Blocks.CHAIN_COMMAND_BLOCK,
            Blocks.REPEATING_COMMAND_BLOCK,
            Blocks.STRUCTURE_BLOCK,
            Blocks.JIGSAW,
            Blocks.END_PORTAL_FRAME,
            Blocks.END_PORTAL,
            Blocks.NETHER_PORTAL
    );

    public static boolean forbidden(Block block) { return block == Blocks.AIR || BLACKLIST.contains(block); }

    public record Args(String blockId, int radius, int count, boolean underwater, boolean intact) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("block_id").forGetter(Args::blockId),
                Codec.INT.optionalFieldOf("radius", 32).forGetter(Args::radius),
                Codec.INT.optionalFieldOf("count", 1).forGetter(Args::count),
                Codec.BOOL.optionalFieldOf("underwater", false).forGetter(Args::underwater),
                Codec.BOOL.optionalFieldOf("intact", false).forGetter(Args::intact)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "mine_block";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "开始一项挖掘/采集任务：走向指定方块并逐块挖掉，挖够数量自动停下。"
                + "block_id 也可以填【概率掉落的物品】，例如 minecraft:apple（苹果）、minecraft:flint（燧石）、"
                + "minecraft:oak_sapling（树苗）：这时会自动找能掉它的方块（如树叶、沙砾），"
                + "按【实际捡到几个】计数，不是按挖了几格计数。这类物品要多翻很多方块，请把 count 设小一点。"
                + "搜索半径默认 32 格；挖矿速度由手上工具决定；掉落物直接进背包；玩家放置的方块会被跳过。"
                + "主人说再挖或继续挖，是新一轮任务，也必须调用工具；只有本次返回开始挖才能答复已开工。不要为同一轮重复调用。"
                + "明确要完整方块、原块或矿石本身时填对应方块ID且intact=true；要西瓜片、苹果、粗铁等填写物品ID。缺工具时说明未开工，禁止换目标重试。"
                + "这个工具只让你自己开工；主人同时叫多位女仆一起做时改用 team_work。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter blockId = StringParameter.create()
                .setDescription("要挖的方块 id（minecraft:iron_ore、minecraft:oak_log），"
                        + "或概率掉落的物品 id（minecraft:apple、minecraft:flint）");
        int maxRadius = com.miao.maidtools.MaidConfig.MINING_MAX_RADIUS.get();
        IntegerParameter radius = IntegerParameter.create()
                .setDescription("搜索半径（格），默认 32，范围 8-" + maxRadius)
                .setMinimum(8).setMaximum(maxRadius).setDefaultValue("32");
        IntegerParameter count = IntegerParameter.create()
                .setDescription("要挖几个，默认 1，范围 1-256；挖够就停")
                .setMinimum(1).setMaximum(256).setDefaultValue("1");
        // addProperties(name, param) already marks the field required; pass false for optional ones.
        root.addProperties("block_id", blockId);
        root.addProperties("radius", radius, false);
        root.addProperties("count", count, false);
        root.addProperties("intact", com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.BoolParameter
                .create().setDescription("要求原块本身时为true，例如完整西瓜、原石头、完整铁矿石。普通挖矿、苹果和西瓜片为false。"),false);
        root.addProperties("underwater", com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.BoolParameter
                .create().setDescription("主人确认后才可以做水下作业；默认 false"), false);
        return root;
    }

    @Override
    public Codec<Args> codec() {
        return Args.CODEC;
    }

    @Override
    public LLMCallback perform(String toolCallId, Args args, LLMCallback callback) {
        return callback.addToolResult(startRequest(callback.getMaid(), args), toolCallId);
    }

    public static String repeatLast(EntityMaid maid) {
        var data = ((IEntityExtension) maid).getPersistentData();
        if (!data.contains(LAST_REQUEST)) return "我没有可重复的挖掘记录，请告诉我要挖什么、挖多少。";
        CompoundTag previous = data.getCompound(LAST_REQUEST);
        String target = previous.getString("block_id");
        if (target.isBlank()) return "上次的挖掘记录读不到了，请重新指定方块和数量。";
        String shortage = MaidHealing.shortage(maid);
        if (shortage != null) return "无法开始任务：" + shortage;
        // A previous underwater permission applied to that job only.
        return startRequest(maid, new Args(target, previous.contains("radius") ? previous.getInt("radius") : 32,
                previous.contains("count") ? previous.getInt("count") : 1, false,previous.getBoolean("intact")));
    }

    private static void remember(EntityMaid maid, Args args) {
        CompoundTag tag = new CompoundTag();
        tag.putString("block_id", args.blockId());
        tag.putInt("radius", args.radius());
        tag.putInt("count", args.count());
        tag.putBoolean("intact",args.intact());
        ((IEntityExtension) maid).getPersistentData().put(LAST_REQUEST, tag);
    }

    public static String pointed(EntityMaid maid,String id,int count,boolean intact) {
        String shortage=MaidHealing.shortage(maid);
        return shortage!=null?shortage:startRequest(maid,new Args(id,16,count,false,intact));
    }

    private static String startRequest(EntityMaid maid, Args args) {
        // All long jobs are mutually exclusive (mining / combat / collecting / smelting / brewing).
        if (BusyRegistry.isBusy(maid.getUUID())) {
            return "我正在" + BusyRegistry.current(maid.getUUID()) + "，做完再叫我。（也可以说“停下”）";
        }
        Level level = maid.level();
        if (!(level instanceof ServerLevel serverLevel)) {
            return "不在服务端，无法挖方块。";
        }
        ResourceLocation id = ResourceLocation.tryParse(args.blockId());
        if (id == null) {
            return "方块 id 不合法：" + args.blockId();
        }
        // An item id with no matching block (apple, flint, sapling) is a COLLECT request, not a
        // "block not found" error: these come from chance-based loot tables.
        if (DropQuery.isCollectableItem(id)) {
            if (args.intact()) return "要完整采集请指定方块 ID，不能用掉落物 ID。未开工。";
            return startCollect(args, maid, serverLevel, id);
        }
        Block block = BuiltInRegistries.BLOCK.get(id);
        if (block == Blocks.AIR) {
            if (args.intact()) return "找不到指定的原方块，未开工。";
            // Accept an ITEM id too (e.g. minecraft:raw_iron): resolve the usual ore block for it.
            String path = id.getPath();
            String orePath = path.startsWith("raw_") ? path.substring(4) + "_ore" : path + "_ore";
            ResourceLocation oreId = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), orePath);
            Block ore = BuiltInRegistries.BLOCK.get(oreId);
            if (ore != Blocks.AIR) {
                block = ore;
            } else {
                return "找不到这个方块：" + args.blockId();
            }
        }
        if (BLACKLIST.contains(block)) {
            return "这个方块不能挖：" + args.blockId();
        }

        int radius = Mth.clamp(args.radius(), 8, com.miao.maidtools.MaidConfig.MINING_MAX_RADIUS.get());
        int want = Mth.clamp(args.count(), 1, 256);

        String missing = MiningManager.checkHarvestTool(maid,block,args.intact());
        if (missing != null) return missing;
        ScanResult scan = scan(serverLevel, maid, block, radius);
        if (scan.natural == 0) {
            String message;
            if (scan.playerPlaced > 0) {
                message = "半径 " + radius + " 格内只有玩家放置的 " + id + "（" + scan.playerPlaced + " 个），我不拆主人盖的东西。";
            } else {
                message = "半径 " + radius + " 格内没有找到 " + id + "。";
            }
            return message;
        }

        int landCount = scan.natural() - scan.underwater();
        if (landCount == 0 && scan.underwater() > 0 && !args.underwater()) {
            LOGGER.info("mine_block underwater-only maid={} block={} underwater={}", maid.getUUID(), id,
                    scan.underwater());
            return "附近只找到水下的 " + id + "（" + scan.underwater()
                    + " 个），水下作业有窒息风险，需要主人确认。确认后请让我用 underwater=true 重新执行。";
        }

        LOGGER.info("mine_block maid={} block={} want={} natural={} underwater={} radius={}",
                maid.getUUID(), id, want, scan.natural(), scan.underwater(), radius);
        String busy = MiningManager.startSolo(maid, block, radius, want, args.underwater(),args.intact());
        if (busy != null) {
            return busy;
        }
        remember(maid, args);
        return (args.intact()?"开始完整采集 ":"开始挖 ") + id + " ×" + Math.min(want, scan.natural())
                + "（附近共 " + scan.natural() + " 个，其中水下 " + scan.underwater() + " 个）。";
    }

    /**
     * Chance-dropped item: find out which nearby blocks can yield it, then collect by real drops.
     * Leaves are the common case (apples / saplings / sticks) and are checked without a scan.
     */
    private static String startCollect(Args args,
            EntityMaid maid, ServerLevel level, ResourceLocation id) {
        net.minecraft.world.item.Item item = BuiltInRegistries.ITEM.get(id);
        int radius = Mth.clamp(args.radius(), 8, com.miao.maidtools.MaidConfig.MINING_MAX_RADIUS.get());
        // Rare drops need many blocks; keep the request small so the job stays useful.
        int want = Math.max(1, Math.min(64, args.count()));
        ItemStack tool = maid.getMainHandItem();

        Block hint = findSourceBlock(maid, level, item, tool, radius);
        if (hint == null) {
            return item.getDescription().getString()
                    + " 是概率掉落的物品，但附近没有找到能掉它的方块（比如苹果需要橡树/深色橡树树叶，"
                    + "燧石需要沙砾）。把我带到对应的方块旁边再说。";
        }
        String busy = MiningManager.startCollect(maid, item, hint, radius, want, args.underwater());
        if (busy != null) {
            return busy;
        }
        remember(maid, args);
        return "开始采集 " + item.getDescription().getString() + " ×" + want
                + "（来源：" + BuiltInRegistries.BLOCK.getKey(hint) + "）。"
                + "这是概率掉落，我会按实际捡到的数量计数。";
    }

    /**
     * Which block should she break for this item? Leaves first when they can yield it, otherwise
     * a small scan over nearby block TYPES (each type is sampled once, not per position).
     */
    private static Block findSourceBlock(EntityMaid maid, ServerLevel level,
            net.minecraft.world.item.Item item, ItemStack tool, int radius) {
        BlockPos origin = maid.blockPosition();
        // Cheap fast-path: leaves give apples / saplings / sticks.
        BlockState oakLeaves = net.minecraft.world.level.block.Blocks.OAK_LEAVES.defaultBlockState();
        if (DropQuery.canDrop(level, oakLeaves, origin, maid, tool, item)) {
            return net.minecraft.world.level.block.Blocks.OAK_LEAVES;
        }
        int r = Math.min(radius, 16);
        java.util.Set<Block> seen = new java.util.HashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-r, -r, -r), origin.offset(r, r, r))) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            Block block = state.getBlock();
            if (!seen.add(block)) {
                continue;   // one sample per block type
            }
            if (DropQuery.canDrop(level, state, pos, maid, tool, item)) {
                return block;
            }
        }
        return null;
    }

    private record ScanResult(int natural, int playerPlaced, int underwater) {
    }

    private static ScanResult scan(ServerLevel level, EntityMaid maid, Block block, int radius) {
        BlockPos center = maid.blockPosition();
        int yRadius = Math.min(radius, 24);
        int natural = 0;
        int playerPlaced = 0;
        int underwater = 0;
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -yRadius, -radius),
                center.offset(radius, yRadius, radius))) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (!state.is(block)) {
                continue;
            }
            if (PlacedBlockTracker.isPlayerPlaced(level.dimension(), pos)) {
                playerPlaced++;
            } else {
                natural++;
                if (!level.getBlockState(pos).getFluidState().isEmpty()
                        || !level.getBlockState(pos.above()).getFluidState().isEmpty()) {
                    underwater++;
                }
            }
        }
        return new ScanResult(natural, playerPlaced, underwater);
    }
}
