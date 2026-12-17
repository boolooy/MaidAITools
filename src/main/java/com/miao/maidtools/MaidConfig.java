package com.miao.maidtools;

import net.neoforged.fml.ModLoadingContext;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Tunables for different modpacks: config/maid_ai_tools-common.toml.
 *
 * Values are read lazily through the spec, so editing the file and using the NeoForge config
 * reload takes effect without a restart.
 */
public final class MaidConfig {

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.IntValue MINING_MAX_MINUTES;
    public static final ModConfigSpec.IntValue MINING_MAX_RADIUS;
    public static final ModConfigSpec.IntValue CHUNK_TICKET_RADIUS;
    public static final ModConfigSpec.DoubleValue DIVE_SECONDS_LIMIT;
    public static final ModConfigSpec.IntValue SMELT_MAX_MINUTES;
    public static final ModConfigSpec.IntValue COLLECT_MAX_MINUTES;
    public static final ModConfigSpec.BooleanValue GUARD_FOLLOW_STATE;
    public static final ModConfigSpec.BooleanValue TELEPORT_WATCH;
    public static final ModConfigSpec.BooleanValue ENVIRONMENT_REACTIONS;
    public static final ModConfigSpec.BooleanValue ENVIRONMENT_GESTURES;
    public static final ModConfigSpec.BooleanValue BODY_MOTIONS;
    public static final ModConfigSpec.BooleanValue IDLE_STOW;
    public static final ModConfigSpec.BooleanValue FACE_EXPRESSIONS;
    public static final ModConfigSpec.BooleanValue DIALOGUE_MOTIONS;
    public static final ModConfigSpec.BooleanValue COMPANIONS,COMPANION_RANDOM,COMPANION_LLM;
    public static final ModConfigSpec.BooleanValue COMPANION_FOOD;
    public static final ModConfigSpec.BooleanValue LIFE_VISITS;
    public static final ModConfigSpec.BooleanValue LIFE_MEMORY;
    public static final ModConfigSpec.BooleanValue MEMORY_CHAT;
    public static final ModConfigSpec.BooleanValue LIFE_AI;
    public static final ModConfigSpec.BooleanValue AUTONOMY;
    public static final ModConfigSpec.BooleanValue DAILY_REFLECTION;
    public static final ModConfigSpec.IntValue LIFE_AI_SECONDS;
    public static final ModConfigSpec.IntValue PROMISE_OFFERS_PER_DAY;
    public static final ModConfigSpec.BooleanValue PROMISE_REWARDS;
    public static final ModConfigSpec.BooleanValue FARM_ASSIST;
    public static final ModConfigSpec.ConfigValue<String> REMOTE_CHAT_LANGUAGE;
    public static final ModConfigSpec.BooleanValue REMOTE_CHAT_ENABLED;
    public static final ModConfigSpec.BooleanValue SUMMON_WITHOUT_CONFIRM;
    public static final ModConfigSpec.DoubleValue MIN_HEALTH_TO_WORK;
    public static final ModConfigSpec.IntValue LLM_CALLS_PER_HOUR, LLM_INTERACTIVE_PER_HOUR, LLM_TIMEOUT_SECONDS;

    public static final ModConfigSpec SPEC;

    static {
        BUILDER.push("mining");
        MINING_MAX_MINUTES = BUILDER
                .comment("单个挖掘任务的最长分钟数，超时自动收工。")
                .defineInRange("maxJobMinutes", 30, 1, 240);
        MINING_MAX_RADIUS = BUILDER
                .comment("mine_block 允许的最大搜索半径（格）。半径越大，扫描越慢；64 约需扫描 160 万格。")
                .defineInRange("maxRadius", 64, 8, 96);
        DIVE_SECONDS_LIMIT = BUILDER
                .comment("水下作业允许的往返秒数上限，超过则跳过该目标（没有水下呼吸时）。")
                .defineInRange("maxDiveSeconds", 10.0, 0.0, 60.0);
        BUILDER.pop();

        BUILDER.push("jobs");
        CHUNK_TICKET_RADIUS = BUILDER
                .comment("任务期间强加载女仆周围区块的半径（区块票据距离，3 即 7x7 区块）。0 表示不强加载。")
                .defineInRange("chunkTicketRadius", 3, 0, 8);
        GUARD_FOLLOW_STATE = BUILDER
                .comment("任务期间是否临时切换为不跟随并钉住日程点，防止 TLM 把她传送回主人身边。")
                .define("guardFollowState", true);
        SMELT_MAX_MINUTES = BUILDER
                .comment("烧炼任务的最长分钟数。")
                .defineInRange("smeltMaxMinutes", 10, 1, 120);
        COLLECT_MAX_MINUTES = BUILDER
                .comment("采集任务的最长分钟数。")
                .defineInRange("collectMaxMinutes", 3, 1, 60);
        MIN_HEALTH_TO_WORK = BUILDER
                .comment("低于这个血量比例时拒绝采集/挖掘类工作（0.15 = 15%）。",
                        "她受伤时会先吃背包里的食物回血；只有又没有食物又重伤才会停下。",
                        "战斗另有更严格的 25% 阈值，因为带伤战斗可能致命。")
                .defineInRange("minHealthToWork", 0.15, 0.0, 0.9);
        BUILDER.pop();

        BUILDER.push("enhancements");
        LIFE_MEMORY=BUILDER.comment("每位女仆记录最近32条生活经历，可供主人查询和同伴回忆。")
                .define("lifeMemory",true);
        MEMORY_CHAT=BUILDER.comment("普通对话按提问提供最多4条记忆和有限的个人偏好、习惯与日记摘要，额外上下文最多720字符。")
                .define("memoryChat",true);
        LIFE_AI=BUILDER.comment("生活事件由当前女仆的模型选择动作和台词。会产生模型请求；关闭后使用本地反应。")
                .define("lifeAI",true);
        AUTONOMY=BUILDER.comment("空闲时根据需求、意愿与关系自主选择短互动；关闭恢复原随机互动。")
                .define("autonomy",true);
        DAILY_REFLECTION=BUILDER.comment("有日记的女仆每日最多一次用模型选出印象最深的真实事件和感受。关闭仍保留本地事实。")
                .define("dailyReflection",true);
        LIFE_AI_SECONDS=BUILDER.comment("同一主人生活反应、同伴对话、每日反思共享的模型请求最小间隔（秒）。")
                .defineInRange("lifeAISeconds",45,10,600);
        PROMISE_OFFERS_PER_DAY=BUILDER.comment("女仆每天最多主动约主人的次数（两次之间至少隔 5 分钟；0 表示关闭主动提议）。")
                .defineInRange("promiseOffersPerDay",2,0,4);
        PROMISE_REWARDS=BUILDER.comment("兑现约定时是否发放回礼、余温增益和经验；关闭后只累计兑现次数。")
                .define("promiseRewards",true);
        LIFE_VISITS=BUILDER.comment("空闲时短距离靠近主人、同伴或动物互动。关闭后不再发起生活小任务。")
                .define("lifeVisits",true);
        COMPANIONS=BUILDER.comment("同主人女仆之间的关心与双人对话。").define("companions",true);
        COMPANION_FOOD=BUILDER.comment("允许空闲女仆从自己的背包分享一份普通食物给饥饿且没有食物的空闲同伴。")
                .define("companionFood",true);
        COMPANION_RANDOM=BUILDER.comment("允许空闲同伴自动发起闲聊。").define("companionRandom",true);
        COMPANION_LLM=BUILDER.comment("使用先发言者的模型生成两句气泡，关闭则只使用本地台词。").define("companionLLM",true);
        BODY_MOTIONS = BUILDER.comment("空闲时叠加手臂、腰胯、腿脚和尾巴动作并允许手动预览。关闭后保留原有视线和气泡。")
                .define("bodyMotions",true);
        IDLE_STOW=BUILDER.comment("无任务、未使用物品时将主副手所有物品收进可用背包格，满包保留并重试。")
                .define("idleStow",true);
        FACE_EXPRESSIONS=BUILDER.comment("动作附带表情，允许表情预览。依赖 bodyMotions。")
                .define("faceExpressions",true);
        DIALOGUE_MOTIONS=BUILDER.comment("空闲时根据等待回复、对话和挖掘结果播放动作。")
                .define("dialogueMotions",true);
        ENVIRONMENT_REACTIONS = BUILDER.comment("天气、远行、跳跃和涉水的头顶气泡及空闲反应。")
                .define("environmentReactions",true);
        ENVIRONMENT_GESTURES = BUILDER.comment("允许空闲女仆配合环境气泡做短动作。关闭后只显示气泡。")
                .define("environmentGestures",true);
        FARM_ASSIST = BUILDER
                .comment("女仆处于 farm 类工作任务时自动收割成熟作物并补种。")
                .define("farmAssist", true);
        TELEPORT_WATCH = BUILDER
                .comment("在日志中记录女仆的异常位移，便于排查传送问题。")
                .define("teleportWatch", true);
        BUILDER.pop();

        BUILDER.push("remoteChat");
        REMOTE_CHAT_ENABLED = BUILDER
                .comment("聊天框输入 -- 开头即可与远处女仆对话（仅限已加载区块中的女仆）。")
                .define("enabled", true);
        REMOTE_CHAT_LANGUAGE = BUILDER
                .comment("远程对话使用的语言代码。正常聊天界面会传客户端语言，远程没有客户端包，",
                        "因此这里默认 zh_cn。英文玩家可改为 en_us。")
                .define("language", "zh_cn");
        SUMMON_WITHOUT_CONFIRM = BUILDER
                .comment("召唤女仆（---过来）时若她在执行任务，是否跳过确认直接打断并传送。",
                        "默认 false：先提示当前任务进度，需要回复 ---确认 才会打断。")
                .define("summonWithoutConfirm", false);
        BUILDER.pop();

        BUILDER.push("llm");
        LLM_CALLS_PER_HOUR = BUILDER
                .comment("每个主人每小时（真实时间）经 LLM 网关发送的 P1-P3 请求上限。")
                .defineInRange("callsPerHour", 30, 0, 600);
        LLM_INTERACTIVE_PER_HOUR = BUILDER
                .comment("每个主人每小时经 LLM 网关发送的 P0 即时交互请求上限（单独预算）。")
                .defineInRange("interactiveCallsPerHour", 20, 0, 200);
        LLM_TIMEOUT_SECONDS = BUILDER
                .comment("P0 即时交互请求的等待超时（秒）；超时后走本地兜底。")
                .defineInRange("timeoutSeconds", 12, 3, 60);
        BUILDER.pop();

        SPEC = BUILDER.build();
    }

    private MaidConfig() {
    }

    public static void register() {
        ModLoadingContext.get().getActiveContainer().registerConfig(ModConfig.Type.COMMON, SPEC);
    }

    public static int miningMaxTicks() {
        return MINING_MAX_MINUTES.get() * 20 * 60;
    }

    public static int smeltMaxTicks() {
        return SMELT_MAX_MINUTES.get() * 20 * 60;
    }

    public static int collectMaxTicks() {
        return COLLECT_MAX_MINUTES.get() * 20 * 60;
    }
}
