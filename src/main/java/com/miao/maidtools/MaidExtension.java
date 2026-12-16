package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.ai.agent.tool.ToolRegister;
import com.github.tartaricacid.touhoulittlemaid.ai.agent.tool.ITool;
import java.util.List;
import java.util.function.Supplier;
import com.github.tartaricacid.touhoulittlemaid.api.ILittleMaid;
import com.github.tartaricacid.touhoulittlemaid.api.LittleMaidExtension;
import com.miao.maidtools.tool.AttackTargetTool;
import com.miao.maidtools.tool.AttackTargetsTool;
import com.miao.maidtools.tool.AnalyzeRecipeTool;
import com.miao.maidtools.tool.BrewPotionTool;
import com.miao.maidtools.tool.CollectFluidTool;
import com.miao.maidtools.tool.CraftItemTool;
import com.miao.maidtools.tool.EquipArmorTool;
import com.miao.maidtools.tool.HarvestCropsTool;
import com.miao.maidtools.tool.MakePotionTool;
import com.miao.maidtools.tool.MineBlockTool;
import com.miao.maidtools.tool.QueryInventoryTool;
import com.miao.maidtools.tool.SmeltTool;
import com.miao.maidtools.tool.StopTaskTool;
import com.miao.maidtools.tool.StoreItemsTool;
import com.miao.maidtools.tool.TillSoilTool;
import com.miao.maidtools.tool.UseItemOnTool;
import com.miao.maidtools.tool.ReclaimBlocksTool;
import com.miao.maidtools.tool.PlaceBlockTool;
import com.miao.maidtools.tool.SearchRegistryTool;
import com.miao.maidtools.tool.TaskStatusTool;

/**
 * Registered through TLM's annotation scan (AnnotatedInstanceUtil#getModExtensions).
 */
@LittleMaidExtension
public class MaidExtension implements ILittleMaid {
    record ToolEntry(Supplier<ITool<?>> factory, String usage) {}

    // Shared by TLM registration and /--help: each new tool needs a player-facing description.
    static final List<ToolEntry> TOOLS = List.of(
            new ToolEntry(MineBlockTool::new, "挖矿或采集指定掉落物，可指定数量、范围和是否潜水"),
            new ToolEntry(QueryInventoryTool::new, "查看女仆背包里的物品和数量"),
            new ToolEntry(UseItemOnTool::new, "对目标使用物品，如用剪刀采集"),
            new ToolEntry(EquipArmorTool::new, "从背包穿戴护甲"),
            new ToolEntry(CraftItemTool::new, "按配方合成物品，按需制作中间材料"),
            new ToolEntry(BrewPotionTool::new, "用酿造台执行酿造步骤"),
            new ToolEntry(CollectFluidTool::new, "用桶或瓶采集水、岩浆、细雪、鱼、蜂蜜或龙息"),
            new ToolEntry(StoreItemsTool::new, "把指定背包物品存入容器"),
            new ToolEntry(TillSoilTool::new, "锄地开垦农田"),
            new ToolEntry(SmeltTool::new, "按配方自动选炉或指定普通熔炉、高炉、烟熏炉烧炼原料"),
            new ToolEntry(StopTaskTool::new, "停止当前长任务"),
            new ToolEntry(AnalyzeRecipeTool::new, "分析配方及缺少的材料"),
            new ToolEntry(MakePotionTool::new, "按目标药水规划并执行酿造"),
            new ToolEntry(HarvestCropsTool::new, "收获成熟作物并补种"),
            new ToolEntry(ReclaimBlocksTool::new, "回收女仆放置的方块或工作站"),
            new ToolEntry(PlaceBlockTool::new, "使用背包里的方块进行放置"),
            new ToolEntry(SearchRegistryTool::new, "查找注册表中的物品或方块 ID"),
            new ToolEntry(AttackTargetsTool::new, "查看附近可攻击的目标"),
            new ToolEntry(AttackTargetTool::new, "指定目标，让女仆近战或远程攻击"),
            new ToolEntry(TaskStatusTool::new, "查询任务、进展与烧炼交付记录"),
            new ToolEntry(com.miao.maidtools.tool.MiningSuppliesTool::new, "委托备货、加单、改数量、分配谁供木料、查进度、继续或取消"),
            new ToolEntry(com.miao.maidtools.tool.TeamWorkTool::new, "同时安排多位女仆：共同挖掘、多工序协作订单、查全队进度、让某人退出或全队停止"),
            new ToolEntry(com.miao.maidtools.tool.GuideTool::new, "带主人去她或同行女仆刚发现的建筑，或结束带路"));

    @Override
    public void registerAITool(ToolRegister register) {
        for (ToolEntry entry : TOOLS) register.register(entry.factory().get());
    }
}
