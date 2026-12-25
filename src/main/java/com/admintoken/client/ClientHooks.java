package com.admintoken.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;

import java.util.List;

public class ClientHooks {
    public static void openAdminTokenScreen(InteractionHand hand) {
        Minecraft.getInstance().setScreen(new AdminTokenScreen(hand));
    }

    public static void handleSuggestionsResponse(int requestId, int start, int end,
                                                 List<String> suggestions, List<String> tooltips) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof AdminTokenScreen screen) {
            screen.applySuggestions(requestId, start, end, suggestions, tooltips);
        }
    }
}
