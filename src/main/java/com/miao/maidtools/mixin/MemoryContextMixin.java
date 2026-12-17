package com.miao.maidtools.mixin;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.UserPromptContexts;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.LifeJournal;
import com.miao.maidtools.MaidAiToolsMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** normalChat stores the original user line separately. Enrich only its outgoing context. */
@Mixin(value=UserPromptContexts.class,remap=false)
abstract class MemoryContextMixin {
    @Inject(method="addContext(Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;Ljava/lang/String;)Ljava/lang/String;",at=@At("RETURN"),cancellable=true,require=0)
    private static void maidTools$memory(EntityMaid maid,String message,CallbackInfoReturnable<String> ci){
        try {
            String raw=ci.getReturnValue();int end=raw.indexOf("</context>");if(end<0)return;
            String facts=LifeJournal.context(maid,message)+com.miao.maidtools.promise.PromiseContext.chat(maid,message);
            if(!facts.isEmpty())ci.setReturnValue(raw.substring(0,end)+facts+raw.substring(end));
        }catch(RuntimeException ex){MaidAiToolsMod.LOGGER.debug("Memory context skipped",ex);}
    }
}
