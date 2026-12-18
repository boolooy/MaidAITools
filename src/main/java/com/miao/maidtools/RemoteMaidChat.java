package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.ChatClientInfo;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.MaidAIChatManager;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.tool.MineBlockTool;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.neoforged.neoforge.event.ServerChatEvent;

/**
 * Remote maid chat: a message starting with "--" is forwarded to one of your maids instead of
 * being broadcast to other players.
 *
 *   --去挖 8 个铁矿            -> nearest owned, reachable maid
 *   --酒狐 去挖 8 个铁矿        -> the maid whose name contains "酒狐"
 *   ---list                  -> list your maids and whether each can be talked to
 *
 * A maid is only reachable when she actually exists as an entity in a LOADED chunk. A maid stored
 * as an item (camera / soul book / other capture mods) or sitting in an unloaded chunk cannot be
 * reached, and the player is told so instead of the message silently going nowhere.
 *
 * The request is handed to TLM's own MaidAIChatManager#chat, so history, tools, TTS and the
 * character setting behave exactly as if you were standing next to her.
 */
public final class RemoteMaidChat {

    public static final String PREFIX = "--";

    private RemoteMaidChat() {
    }

    public static void onServerChat(ServerChatEvent event) {
        String raw = event.getRawText();
        if (raw == null || !raw.startsWith(PREFIX)) return;
        event.setCanceled(true);
        ServerPlayer player = event.getPlayer();
        boolean command = raw.startsWith("---");
        String body = raw.substring(command ? 3 : 2).strip();
        player.server.execute(() -> {
            if (command) handleCommand(player, body.replace('　', ' '));
            else if (!MaidConfig.REMOTE_CHAT_ENABLED.get()) tell(player, "远程聊天已关闭。");
            else dispatch(player, body, false);
        });
    }

    private static void handleCommand(ServerPlayer player, String body) {
        if (body.isEmpty() || body.equalsIgnoreCase("help")) {
            tell(player,"指令示例：---位置、---带路。输入 /--help 查看分类帮助。");
            return;
        }
        if (FarmPlots.reply(player, body)) return;
        if (body.matches("(?:同意|拒绝)(?:补粮|补工具)(?:\\s+.+)?")) {
            FoodVisit.handle(player, body);
            return;
        }
        if (SmeltManager.handleFuelPermissionReply(player, body)) return;
        if (!MaidConfig.REMOTE_CHAT_ENABLED.get()) { tell(player,"远程聊天已关闭。"); return; }
        if(body.equals("关于")){About.tell(player);return;}
        if(body.equalsIgnoreCase("AI统计")){tell(player,HouseholdBudget.of(player).report()+"\n"+com.miao.maidtools.llm.LlmGateway.report(player.getUUID()));return;}
        if(body.matches("约定(?:[+\\-].*|\\s.*)?")){tell(player,com.miao.maidtools.promise.PromiseCommands.handle(player,body));return;}
        if(body.equals("出行") || body.startsWith("出行 ")){
            String[] parts=body.split("\\s+",3);
            var m=parts.length==3?VoiceOrders.unique(ownedMaids(player),parts[2]):null;
            tell(player,m==null?"---出行 船跟随/马跟随/船到点/马到点/沿视线/靠岸/记下码头/返航/船送货/马送货/船往返/马往返/状态/停止/下乘/清除往返记录 女仆名":MountedTravel.command(player,m,parts[1]));return;
        }
        if(body.equals("赠礼") || body.startsWith("赠礼 ")){
            String name=body.substring(2).strip();var m=name.isEmpty()?null:VoiceOrders.unique(ownedMaids(player),name);
            tell(player,m==null?"用法：---赠礼 女仆名（送出主手一件，请指定唯一女仆）":OwnerGifts.give(player,m));return;
        }
        if(body.equals("手账") || body.startsWith("手账 ")) {
            String name=body.length()>2?body.substring(2).strip():"";
            var own=ownedMaids(player);
            var m=name.isEmpty()?(own.size()==1?own.getFirst():null):VoiceOrders.unique(own,name);
            if(m==null){
                tell(player,name.isEmpty()?(own.isEmpty()?"没有已加载的女仆。":"你有"+own.size()+"位已加载的女仆，请用 ---手账 女仆名 指定一位。"):"没有找到唯一已加载的女仆："+name);
                return;
            }
            tell(player,GrowthHandbook.open(player,m));return;
        }
        if(body.equals("习惯") || body.startsWith("习惯 ")) {
            String[] parts=body.split("\\s+",3);
            var own=ownedMaids(player);
            var m=parts.length==3?VoiceOrders.unique(own,parts[2]):own.size()==1?own.getFirst():null;
            tell(player,m==null?"请指定唯一女仆，例如 ---习惯 查看 大正":LifeJournal.guide(player,m,parts.length<2?"查看":parts[1]));return;
        }
        if(body.equals("回忆") || body.startsWith("回忆 ")) {
            String[] parts=body.split("\\s+",3);
            String filter=parts.length==1?"全部":parts[1];
            if(!filter.matches("全部|宠物|地点|同伴|纪念|偏好|工作|珍藏")){tell(player,"---回忆 全部/宠物/地点/同伴/纪念/偏好/工作/珍藏 [女仆名]");return;}
            var own=ownedMaids(player);
            var m=parts.length==3?VoiceOrders.unique(own,parts[2]):own.isEmpty()?null:own.getFirst();
            tell(player,m==null?"请指定一位已加载的女仆。":LifeJournal.recall(player,m,filter));return;
        }
        if(body.equals("互动") || body.startsWith("互动 ")) {
            if(body.equals("互动")){tell(player,"---互动 摸摸宠物 / 摸摸小动物 / 摸摸新春的头 / 到我面前来 / 递给我一份口粮 / 指给我看 / 停止互动");return;}
            var command=body.substring(3).strip();
            if(command.equals("停止互动")){tell(player,LifeVisits.stop(player));return;}
            var owned=ownedMaids(player);if(owned.isEmpty()){tell(player,"没有已加载的女仆。");return;}
            String result=LifeEvents.request(player,owned.getFirst(),command);
            tell(player,result==null?"输入 ---互动 查看选项。":result);return;
        }
        if(body.equals("同伴") || body.startsWith("同伴 ")){tell(player,MaidCompanions.command(player,body));return;}
        if(body.equals("动作") || body.startsWith("动作 ") || body.equals("表情") || body.startsWith("表情 ")) {tell(player,MaidActionManager.preview(player,body));return;}
        if ("@＠!！?？#＃".indexOf(body.charAt(0)) >= 0) {
            symbolCommand(player,body);
            return;
        }
        if (body.equalsIgnoreCase("list")) {
            listMaids(player);
            return;
        }
        // "---where" / "---where 酒狐": locate a maid even when her chunk is unloaded. Only maids
        // actually picked up as an item are reported as unavailable.
        if (body.equalsIgnoreCase("where") || body.toLowerCase(Locale.ROOT).startsWith("where ")
                || body.matches("(?:在哪|位置)(?: .*|$)")) {
            whereMaids(player, body.replaceFirst("(?i)^(?:where|在哪|位置)\\s*", ""));
            return;
        }
        // Summon confirmation flow is handled before anything else, so "--确认" is never sent to
        // the LLM (where it would just look like a stray chat message).
        if (MaidSummon.isConfirmMessage(body) && MaidSummon.confirm(player)) {
            return;
        }
        if (MaidSummon.isCancelMessage(body) && MaidSummon.cancel(player)) {
            return;
        }
        // Handled by name through the registry, so a parked dig can be dropped while she is unloaded.
        var cancelDig = java.util.regex.Pattern.compile("(?:(.+?) +)?取消挖掘(?: +(.+))?").matcher(body);
        if (cancelDig.matches()) {
            tell(player, SoloMineOrders.cancel(player, cancelDig.group(1) != null ? cancelDig.group(1) : cancelDig.group(2)));
            return;
        }
        dispatch(player, body, true);
    }

    private static void dispatch(ServerPlayer player, String body, boolean command) {
        List<EntityMaid> owned = ownedMaids(player);
        if (command && (body.equals("协作备货") || body.startsWith("协作备货 "))) {
            tell(player, TeamOrder.start(player, owned, body.split("\\s+")));
            return;
        }
        if (command && (body.equals("协作挖掘") || body.startsWith("协作挖掘 "))) {
            tell(player, MiningManager.startTogether(owned, body.split("\\s+")));
            return;
        }

        // A summon request may target a maid whose chunk is NOT loaded: her position is known from
        // the registry, so we can load that chunk and bring her over. Chat still needs her loaded.
        if (command && tryRemoteSummon(player, body, owned)) {
            return;
        }
        if (owned.isEmpty()) {
            tell(player, "你还没有已加载的女仆。女仆当前不能对话：她不在可加载区块内，或已被收回物品栏。"
                    + "（想知道她在哪里，可以输入 ---where）");
            return;
        }

        // Optional "<name> <message>" addressing: the first word may be a maid name.
        if(!command && !body.startsWith("@") && !body.startsWith("＠")) {
            if(MiningManager.control(player,owned.getFirst(),body,false) || PointOrders.handle(player,owned.getFirst(),body)) return;
            String result=VoiceOrders.route(player,owned,body);
            if(result!=null){if(!result.isEmpty())tell(player,result);return;}
        }
        EntityMaid chosen = null;
        String message = body;
        if (!command && (body.startsWith("@") || body.startsWith("＠"))) {
            var address = java.util.regex.Pattern.compile("^[@＠]([^:：]+)[:：](.+)$").matcher(body);
            if (!address.matches()) { tell(player,"点名聊天：--@女仆全名:想说的话"); return; }
            String name = address.group(1).strip();
            var hits = owned.stream().filter(m -> m.getName().getString().equalsIgnoreCase(name)).toList();
            if (hits.size() != 1) { tell(player,"未找到唯一已加载的女仆：" + name); return; }
            forward(player, hits.getFirst(), address.group(2).strip());
            return;
        }
        int space = firstSeparator(body);
        if (space > 0) {
            String first = body.substring(0, space).toLowerCase(Locale.ROOT);
            List<EntityMaid> named = owned.stream()
                    .filter(maid -> maid.getName().getString().toLowerCase(Locale.ROOT).contains(first))
                    .toList();
            if (!named.isEmpty()) {
                var exact = named.stream().filter(m -> m.getName().getString().equalsIgnoreCase(body.substring(0, space))).toList();
                if(exact.size()!=1 && named.size()!=1){tell(player,command?"名字不唯一，请输入 ---女仆全名 指令。":"名字不唯一，请用 --@女仆全名:内容 点名。");return;}
                chosen = exact.size() == 1 ? exact.getFirst() : named.getFirst();
                message = body.substring(space + 1).trim();
            } else if (body.indexOf(' ') < 0 && body.indexOf('　') < 0) {
                // A single word that matches nobody: probably a mistyped name, not a real message.
                tell(player, "没有找到名字含“" + first + "”的女仆。用 ---list 查看你的女仆。");
                return;
            }
        }
        if (chosen == null) {
            chosen = nearest(player, owned);
            if (command && MaidSocial.guideCommand(message)) {
                chosen=guideTarget(player,owned,message);
            }
        }
        if (message.isEmpty()) {
            tell(player, "要对 " + chosen.getName().getString() + " 说什么？格式：--女仆名 内容");
            return;
        }
        if (!command) { forward(player, chosen, message); return; }
        // "Come here" is a real action, not a chat line: interrupt + teleport (with confirmation
        if (MaidSocial.guideCommand(message)) {
            tell(player,"["+chosen.getName().getString()+"] "+MaidSocial.guide(chosen,player,message)); return;
        }
        if (MaidSocial.preference(chosen, message)) {
            tell(player, chosen.getName().getString() + "记住了这次的探索距离偏好。");
            return;
        }
        // when she is busy). Everything else still goes to the LLM as before.
        if (MaidSummon.isSummonMessage(message)) {
            MaidSummon.request(player, chosen);
            return;
        }
        if (message.matches("(?:再挖(?:点|一点|一些|一次)|继续挖(?:矿)?|接着挖)(?:吧)?[。！!]?")) {
            String result = MineBlockTool.repeatLast(chosen);
            MaidAiToolsMod.LOGGER.info("repeat mining maid={} result={}", chosen.getUUID(), result);
            tell(player, "[" + chosen.getName().getString() + "] " + result);
            return;
        }
        var till=java.util.regex.Pattern.compile("(?:帮我|请)?(?:耕地|锄地|翻地|开垦农田)\\s*(\\d{1,3})?\\s*(?:格|块)?").matcher(message);
        if(till.matches()){
            int count=till.group(1)==null?24:Integer.parseInt(till.group(1));
            tell(player,"["+chosen.getName().getString()+"] "+FarmPlots.request(chosen,count,12));return;
        }
        String teamReply = TeamOrder.reply(chosen, message);
        if (teamReply != null) { tell(player, teamReply); return; }
        if (message.equals("下矿备货")) {
            tell(player,"[" + chosen.getName().getString() + "] " + MiningSupplies.command(chosen,"stock",2,64,"owner"));
            return;
        }
        if (message.equals("备货进度") || message.equals("继续备货") || message.equals("取消备货") || message.equals("火把减半")) {
            String result = switch (message) {
                case "火把减半" -> MiningSupplies.halveTorches(chosen);
                case "继续备货" -> MiningSupplies.command(chosen,"resume",-1,-1,"keep");
                case "取消备货" -> MiningSupplies.command(chosen,"cancel",-1,-1,"keep");
                default -> MiningSupplies.status(chosen);
            };
            tell(player,"[" + chosen.getName().getString() + "] " + result);
            return;
        }
        if (message.equals("绑定成品箱") || message.equals("这是成品箱") || message.equals("解除成品箱")) {
            tell(player, "[" + chosen.getName().getString() + "] " + SmeltManager.bindBox(player, chosen, message.equals("解除成品箱")));
            return;
        }
        if (message.matches("(?:烧炼记录|上次烧了多少|上次烧的放哪了|昨天烧了多少(?:[，,、]?放哪了)?)[？?。]?")) {
            tell(player, "[" + chosen.getName().getString() + "] " + SmeltManager.receipts(chosen, message.startsWith("烧炼记录"), message.startsWith("昨天")));
            return;
        }
        tell(player,"未知指令，输入 --- 后按 Tab 选指令；日常聊天用 --。");
    }

    /**
     * Summon by registry, including maids in unloaded chunks.
     *
     * @return true when the message was a summon request and has been handled.
     */
    private static boolean tryRemoteSummon(ServerPlayer player, String body, List<EntityMaid> owned) {
        // Split off an optional maid name, then check whether the rest is a summon request.
        String name = null;
        String message = body;
        int space = firstSeparator(body);
        if (space > 0 && !MaidSummon.isSummonMessage(body)) {
            name = body.substring(0, space);
            message = body.substring(space + 1).trim();
        }
        if (!MaidSummon.isSummonMessage(message) && !MaidSummon.isSummonMessage(body)) {
            return false;
        }
        // Prefer an already-loaded maid.
        EntityMaid chosen = null;
        if (name != null) {
            summonNamed(player,name,false);return true;
        } else if (!owned.isEmpty()) {
            chosen = nearest(player, owned);
        }
        if (chosen != null) {
            MaidSummon.request(player, chosen);
            return true;
        }
        summonNamed(player,"",false);
        return true;
    }

    private static void summonNamed(ServerPlayer player,String name,boolean exactOnly){
        var known=MaidRegistry.ofOwner(player.getServer(),player.getUUID());
        var matches=known.stream().filter(i->i.name().equalsIgnoreCase(name)).toList();
        if(matches.isEmpty() && !exactOnly)matches=known.stream().filter(i->i.name().toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT))).toList();
        if(matches.size()!=1){tell(player,matches.isEmpty()?"没有匹配的女仆记录，请用 ---list 查看。":"有多个匹配，请用 ---@女仆全名:!召唤 指定一位。");return;}
        var info=matches.getFirst();
        for(var maid:ownedMaids(player))if(maid.getUUID().equals(info.id())){MaidSummon.request(player,maid);return;}
            if (info.stored()) {
                 tell(player, info.name() + " 已收为物品，无法召唤。把她放出来后再试。");
                return;
            }
            tell(player, info.name() + " 位于 " + info.describeLocation() + "，正在加载该区块…");
            EntityMaid loaded = MaidRegistry.loadAndGet(player.getServer(), info);
            if (loaded == null) {
                tell(player, "没能加载她所在的区块，暂时无法召唤。可以到她附近再试，"
                        + "或给基地加一个区块加载器。");
                return;
            }
            MaidSummon.request(player, loaded);
    }

    private static EntityMaid guideTarget(ServerPlayer p,List<EntityMaid> owned,String cmd){
        if(MaidSocial.declinesGuide(cmd))return owned.stream().filter(MaidSocial::guiding).findFirst().orElse(owned.getFirst());
        return MaidSocial.guideFor(p,owned,owned.getFirst());
    }

    // @ selects an exact name; only the first character after the colon is syntax.
    private static void symbolCommand(ServerPlayer p,String body){
        String name=null;
        if(body.startsWith("@")||body.startsWith("＠")){
            var address=java.util.regex.Pattern.compile("^[@＠]([^:：]+)[:：](.+)$").matcher(body);
            if(!address.matches()){tell(p,"点名指令：---@女仆全名:!动作，例如 ---@新春酒狐:!带路");return;}
            name=address.group(1).strip();body=address.group(2).strip();
            if(name.isEmpty()||body.isEmpty()){tell(p,"名字和内容不能为空。");return;}
        }
        char prefix=body.charAt(0);
        String cmd=body.substring(1).strip().replace('＋','+').replace('－','-');
        boolean action=prefix=='!'||prefix=='！',query=prefix=='?'||prefix=='？',reply=prefix=='#'||prefix=='＃';
        if(query && (cmd.equals("位置")||cmd.startsWith("位置 ")||cmd.startsWith("位置　"))){
            String arg=cmd.substring(2).strip();
            if(name!=null&&!arg.isEmpty()){tell(p,"只需指定一个查询对象。");return;}
            whereMaids(p,name==null?arg:name,name!=null);return;
        }
        if(action && cmd.equals("召唤") && name!=null){summonNamed(p,name,true);return;}
        if(action && cmd.equals("取消挖掘")){tell(p,SoloMineOrders.cancel(p,name));return;}
        var owned=ownedMaids(p);EntityMaid target=null;
        if(name!=null){String exact=name;var hits=owned.stream().filter(m->m.getName().getString().equalsIgnoreCase(exact)).toList();
            if(hits.size()!=1){tell(p,"未找到唯一已加载的女仆「"+name+"」，请用 ---list 查看。");return;}target=hits.getFirst();}
        if(reply){taskReply(p,target,cmd);return;}
        if(action && name==null && cmd.equals("召唤")){tryRemoteSummon(p,"召唤",owned);return;}
        if(action && name==null && (cmd.startsWith("协作备货|")||cmd.startsWith("协作挖掘|"))){
            String[] args=cmd.split("\\|",-1);
            for(int i=0;i<args.length;i++){
                args[i]=args[i].strip();
                if(args[i].isEmpty()){tell(p,"每个 | 之间都需要填写内容。");return;}
            }
            tell(p,args[0].equals("协作备货")?TeamOrder.start(p,owned,args):MiningManager.startTogether(owned,args));return;
        }
        if(owned.isEmpty()){tell(p,"没有已加载的女仆。");return;}
        if(target==null)target=action && MaidSocial.guideCommand(cmd)?guideTarget(p,owned,cmd):owned.getFirst();
        if(!action&&!query){tell(p,"点名指令示例：---@新春酒狐:!带路。聊天请用 --。");return;}
        String result=null;
        if(action && MaidSocial.guideCommand(cmd))result=MaidSocial.guide(target,p,cmd);
        else if(action && MaidSocial.preference(target,cmd))result="记住探索距离了。";
        else if(query && cmd.equals("备货"))result=MiningSupplies.status(target);
        else if(query && (cmd.equals("协作")||cmd.equals("个人协作")))result=TeamOrder.reply(target,cmd.equals("协作")?"全队进度":"你的协作进度");
        else if(action && (cmd.equals("继续备货")||cmd.equals("取消备货")))result=MiningSupplies.command(target,cmd.equals("继续备货")?"resume":"cancel",-1,-1,"keep");
        else if(action && (cmd.equals("继续协作")||cmd.equals("取消协作")))result=TeamOrder.reply(target,cmd);
        else {tell(p,"未知符号指令；输入 /--help 查看用法。");return;}
        tell(p,"["+target.getName().getString()+"] "+(result==null?"没有对应的协作订单。":result));
    }

    private static void taskReply(ServerPlayer p,EntityMaid target,String cmd){
        boolean yes=cmd.endsWith("+");
        boolean handled=switch(cmd){
            case "燃料+","燃料-" -> SmeltManager.fuelReply(p,target,yes);
            case "召唤+","召唤-" -> MaidSummon.awaitingConfirmation(p) && (target==null||MaidSummon.awaiting(p,target)) && (yes?MaidSummon.confirm(p):MaidSummon.cancel(p));
            case "耕地+","耕地-" -> (target==null||FarmPlots.awaiting(p,target)) && FarmPlots.reply(p,yes?"同意耕地":"换一块");
            case "耕地取消" -> {
                if(target!=null&&!FarmPlots.awaiting(p,target)){boolean stopped=FarmPlots.stop(target);if(stopped)tell(p,"已停止该女仆耕地。");yield stopped;}
                yield FarmPlots.reply(p,"取消耕地");
            }
            case "补粮+","补粮-" -> FoodVisit.handle(p,(yes?"同意补粮":"拒绝补粮")+(target==null?"":" "+target.getUUID()));
            case "补工具+","补工具-" -> FoodVisit.handle(p,(yes?"同意补工具":"拒绝补工具")+(target==null?"":" "+target.getUUID()));
            default -> false;
        };
        if(!handled)tell(p,"没有匹配的待办或回复格式不正确："+cmd+"。用 /--help 查看符号用法。");
    }

    private static void forward(ServerPlayer player, EntityMaid maid, String message) {
        try {
            if (LifeJournal.preference(player,maid,message) || MiningManager.control(player,maid,message,true) || PointOrders.handle(player,maid,message) || MaidSocial.guideReply(player,maid,message)) return;
            com.miao.maidtools.promise.PromiseIntake.listen(player, maid, message);
            MaidAIChatManager manager = maid.getAiChatManager();
            if (manager == null) {
                tell(player, maid.getName().getString() + " 当前不能对话：她的 AI 聊天没有初始化。");
                return;
            }
            // Do NOT use ChatClientInfo.fromMaid(): it reads Minecraft.getInstance(), a CLIENT-only
            // class, and would crash a dedicated server. The client sends its language in the normal
            // chat packet; a chat-line command has no such packet, so it is configurable instead.
            ChatClientInfo info = new ChatClientInfo(MaidConfig.REMOTE_CHAT_LANGUAGE.get(),
                    maid.getName().getString(), List.of());
            MaidAiToolsMod.LOGGER.info("remote chat player={} maid={} message={}",
                    player.getGameProfile().getName(), maid.getUUID(), message);
            manager.chat(message, info, player);
        } catch (Throwable throwable) {
            MaidAiToolsMod.LOGGER.warn("remote chat failed: {}", throwable.toString());
            tell(player, "远程对话失败：" + throwable.getMessage());
        }
    }

    private static void listMaids(ServerPlayer player) {
        List<EntityMaid> owned = ownedMaids(player);
        java.util.List<MaidRegistry.MaidInfo> known =
                MaidRegistry.ofOwner(player.getServer(), player.getUUID());
        if (known.isEmpty()) {
            tell(player, "没有找到你名下的女仆记录。女仆需要在本模组运行期间出现过一次才会被登记。");
            return;
        }
        tell(player, "你的女仆（共 " + known.size() + " 位，含未加载的）：");
        for (MaidRegistry.MaidInfo info : known) {
            String status = info.loaded() ? TaskStatus.describe(info.id()) : SoloMineOrders.pending(info.id());
            tell(player, "- " + info.name() + "：" + info.describeLocation()
                    + (status == null ? "" : "，" + status));
        }
        tell(player, "对她说：--女仆名 内容（需已加载）；查位置：---where 女仆名；召唤：---女仆名 过来。");
    }

    /** Reports where a maid is, using the registry that survives chunk unloading. */
    private static void whereMaids(ServerPlayer player, String name) {
        whereMaids(player,name,false);
    }
    private static void whereMaids(ServerPlayer player,String name,boolean exact) {
        java.util.List<MaidRegistry.MaidInfo> known =
                MaidRegistry.ofOwner(player.getServer(), player.getUUID());
        if (known.isEmpty()) {
            tell(player, "还没有你的女仆位置记录。让她在本模组运行期间出现一次即可登记。");
            return;
        }
        boolean matched = false;
        for (MaidRegistry.MaidInfo info : known) {
            if (exact ? !info.name().equalsIgnoreCase(name) : !info.name().toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT))) {
                continue;
            }
            matched = true;
            if (info.stored()) {
                tell(player, info.name() + " 已收为物品，没有当前实体坐标。把她放出来后再试。");
            } else {
                tell(player, info.name() + " 的位置：" + info.describeLocation());
            }
        }
        if (!matched) {
            tell(player, "没有找到名字含“" + name + "”的女仆记录。用 ---list 查看全部。");
        }
    }

    /** All of this player's maids that exist as entities in loaded chunks, nearest first. */
    static List<EntityMaid> ownedMaids(ServerPlayer player) {
        UUID owner = player.getUUID();
        List<EntityMaid> out = new ArrayList<>();
        for (ServerLevel level : player.getServer().getAllLevels()) {
            // getEntities iterates the LOADED entity sections only, so maids in unloaded chunks (or
            // stored as items) are naturally excluded - exactly the requested behaviour.
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), m -> true)) {
                if (!maid.isAlive() || maid.isRemoved()) {
                    continue;
                }
                if (!owner.equals(maid.getOwnerUUID())) {
                    continue;
                }
                out.add(maid);
            }
        }
        out.sort(Comparator.comparing((EntityMaid m)->m.level()!=player.level()).thenComparingDouble(player::distanceToSqr));
        return out;
    }

    private static EntityMaid nearest(ServerPlayer player, List<EntityMaid> maids) {
        return maids.isEmpty()?null:maids.getFirst();
    }

    private static int firstSeparator(String body) {
        int space = body.indexOf(' ');
        int fullWidth = body.indexOf('　');
        if (space < 0) {
            return fullWidth;
        }
        if (fullWidth < 0) {
            return space;
        }
        return Math.min(space, fullWidth);
    }

    private static void tell(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal("[远程女仆] " + text));
    }
}
