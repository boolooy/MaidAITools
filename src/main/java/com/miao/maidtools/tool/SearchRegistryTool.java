package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.agent.tool.ITool;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * search_registry: let the LLM discover blocks/items that exist in this modded pack.
 *
 * The model only knows vanilla ids, so when the player names a modded thing ("齿轮", "传送带")
 * it can search the game registry and learn the exact id + localized name, then pass that id to
 * mine_block / place_block.
 */
public class SearchRegistryTool implements ITool<SearchRegistryTool.Args> {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final int LIMIT = 12;

    public record Args(String query, String kind) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("query").forGetter(Args::query),
                Codec.STRING.optionalFieldOf("kind", "both").forGetter(Args::kind)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "search_registry";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "按关键词搜索这个整合包里真实存在的方块和物品，返回它们的准确 id 和显示名。"
                + "当主人提到你不认识的模组物品/方块（比如“齿轮”“传送带”“蒸汽机”）时先用它查 id，"
                + "再把 id 交给 mine_block / place_block。kind 可选 both / block / item / entity。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter query = StringParameter.create()
                .setDescription("关键词，可以是中文名、英文名或 id 片段，例如 齿轮、cogwheel、create:");
        StringParameter kind = StringParameter.create()
                .setDescription("搜索范围：both（默认）、block、item 或 entity");
        root.addProperties("query", query);
        root.addProperties("kind", kind, false);
        return root;
    }

    @Override
    public Codec<Args> codec() {
        return Args.CODEC;
    }

    @Override
    public LLMCallback onCall(String toolCallId, Args args, LLMCallback callback) {
        String query = args.query() == null ? "" : args.query().trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            return callback.addToolResult("请给出搜索关键词。", toolCallId);
        }
        String kind = args.kind() == null ? "both" : args.kind().trim().toLowerCase(Locale.ROOT);

        List<String> hits = new ArrayList<>();
        boolean wantBlocks = "both".equals(kind) || "block".equals(kind);
        boolean wantItems = "both".equals(kind) || "item".equals(kind);
        boolean wantEntities = "both".equals(kind) || "entity".equals(kind);

        if (wantBlocks) {
            for (Block block : BuiltInRegistries.BLOCK) {
                if (hits.size() >= LIMIT) {
                    break;
                }
                ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
                if (id == null) {
                    continue;
                }
                String name = block.getName().getString();
                if (matches(query, id.toString(), name)) {
                    hits.add("[方块] " + id + "（" + name + "）");
                }
            }
        }
        if (wantItems) {
            for (Item item : BuiltInRegistries.ITEM) {
                if (hits.size() >= LIMIT) {
                    break;
                }
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                if (id == null) {
                    continue;
                }
                String name = new ItemStack(item).getHoverName().getString();
                if (matches(query, id.toString(), name)) {
                    hits.add("[物品] " + id + "（" + name + "）");
                }
            }
        }
        if (wantEntities) {
            for (net.minecraft.world.entity.EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                if (hits.size() >= LIMIT) {
                    break;
                }
                ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
                if (id == null) {
                    continue;
                }
                String name = type.getDescription().getString();
                if (matches(query, id.toString(), name)) {
                    hits.add("[实体] " + id + "（" + name + "）");
                }
            }
        }

        String result;
        if (hits.isEmpty()) {
            result = "没有找到包含“" + args.query() + "”的方块、物品或实体。";
        } else {
            result = "找到 " + hits.size() + " 个结果：" + String.join("；", hits);
        }
        LOGGER.info("search_registry query={} kind={} hits={}", args.query(), kind, hits.size());
        return callback.addToolResult(result, toolCallId);
    }

    private static boolean matches(String query, String id, String name) {
        return id.toLowerCase(Locale.ROOT).contains(query)
                || name.toLowerCase(Locale.ROOT).contains(query);
    }
}
