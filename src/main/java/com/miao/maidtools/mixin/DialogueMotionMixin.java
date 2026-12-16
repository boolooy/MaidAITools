package com.miao.maidtools.mixin;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.MaidAIChatManager;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.response.ResponseChat;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMMessage;
import com.miao.maidtools.MaidActionManager;
import java.net.http.HttpRequest;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe normal conversations only, never alter their messages, tools or response. */
@Mixin(value=LLMCallback.class,remap=false)
abstract class DialogueMotionMixin {
    @Unique private Object maidTools$turn;

    @Inject(method="<init>(Lcom/github/tartaricacid/touhoulittlemaid/ai/manager/entity/MaidAIChatManager;Ljava/util/List;)V",at=@At("RETURN"),require=0)
    private void maidTools$start(MaidAIChatManager manager,List<LLMMessage> messages,CallbackInfo ci){
        if(getClass().equals(LLMCallback.class)) {
            maidTools$turn=new Object();
            MaidActionManager.conversation(manager.getMaid(),maidTools$turn,true,null);
        }
    }

    @Inject(method="onSuccess(Lcom/github/tartaricacid/touhoulittlemaid/ai/manager/response/ResponseChat;)V",at=@At("RETURN"),require=0)
    private void maidTools$answer(ResponseChat response,CallbackInfo ci){
        if(maidTools$turn!=null) MaidActionManager.conversation(((LLMCallback)(Object)this).getMaid(),maidTools$turn,false,response.getChatText());
    }

    @Inject(method="onFailure(Ljava/net/http/HttpRequest;Ljava/lang/Throwable;I)V",at=@At("HEAD"),require=0)
    private void maidTools$error(HttpRequest req,Throwable error,int status,CallbackInfo ci){
        if(maidTools$turn!=null) MaidActionManager.conversation(((LLMCallback)(Object)this).getMaid(),maidTools$turn,false,null);
    }
}
