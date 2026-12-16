package com.miao.maidtools.mixin;

import com.miao.maidtools.client.MaidCompletions;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CommandSuggestions.class, remap = false)
abstract class TeamNameSuggestionsMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private Screen screen;
    @Shadow @Final private EditBox input;
    @Shadow private CompletableFuture<Suggestions> pendingSuggestions;
    @Shadow private boolean allowSuggestions;
    @Shadow boolean keepSuggestions;
    @Shadow public abstract void showSuggestions(boolean narrate);
    @Unique private CompletableFuture<Suggestions> maidtools$names;
    @Unique private long maidtools$refreshAt;

    @Inject(method = "updateCommandInfo", at = @At("TAIL"))
    private void maidtools$suggestNames(CallbackInfo ci) {
        if (!(screen instanceof ChatScreen) || keepSuggestions || minecraft.player == null) return;
        String text = input.getValue();
        int cursor = input.getCursorPosition();
        String before = text.substring(0, cursor);
        if (!before.startsWith("---") && !before.matches("^--[@＠][^:：]*$")) return;

        var connection = minecraft.player.connection;
        long now=net.minecraft.Util.getMillis();
        if (maidtools$names == null || maidtools$names.isCompletedExceptionally() || maidtools$names.isDone() && now>=maidtools$refreshAt) {
            var dispatcher = connection.getCommands();
            if (dispatcher.getRoot().getChild("maidtools") == null || dispatcher.getRoot().getChild("maidtools").getChild("maid_names") == null) return;
            var parse = dispatcher.parse("maidtools maid_names ", connection.getSuggestionsProvider());
            maidtools$names = dispatcher.getCompletionSuggestions(parse);
            maidtools$refreshAt=now+5000;
        }
        var future = maidtools$names.thenApply(result -> MaidCompletions.complete(text,cursor,
                result.getList().stream().map(Suggestion::getText).toList(),
                ()->net.minecraft.core.registries.BuiltInRegistries.BLOCK.keySet().stream().map(Object::toString)));
        pendingSuggestions = future;
        future.thenRun(() -> minecraft.execute(() -> {
            if (minecraft.screen == screen && pendingSuggestions == future && allowSuggestions && input.getCursorPosition() == cursor
                    && input.getValue().equals(text) && minecraft.options.autoSuggestions().get()) showSuggestions(false);
        }));
    }
}
