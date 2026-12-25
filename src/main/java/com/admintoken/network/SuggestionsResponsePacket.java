package com.admintoken.network;

import com.admintoken.client.ClientHooks;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public class SuggestionsResponsePacket {
    private static final int MAX_TEXT_LENGTH = 128;

    private final int requestId;
    private final int start;
    private final int end;
    private final List<String> suggestions;
    private final List<String> tooltips;

    public SuggestionsResponsePacket(int requestId, int start, int end,
                                     List<String> suggestions, List<String> tooltips) {
        this.requestId = requestId;
        this.start = start;
        this.end = end;
        this.suggestions = suggestions;
        this.tooltips = tooltips;
    }

    public static void encode(SuggestionsResponsePacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.requestId);
        buf.writeVarInt(msg.start);
        buf.writeVarInt(msg.end);
        int count = Math.min(msg.suggestions.size(), RequestSuggestionsPacket.MAX_SUGGESTIONS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            buf.writeUtf(msg.suggestions.get(i), MAX_TEXT_LENGTH);
            String tip = i < msg.tooltips.size() ? msg.tooltips.get(i) : "";
            buf.writeUtf(tip, MAX_TEXT_LENGTH);
        }
    }

    public static SuggestionsResponsePacket decode(FriendlyByteBuf buf) {
        int requestId = buf.readVarInt();
        int start = buf.readVarInt();
        int end = buf.readVarInt();
        int count = Math.min(buf.readVarInt(), RequestSuggestionsPacket.MAX_SUGGESTIONS);
        List<String> suggestions = new ArrayList<>(count);
        List<String> tooltips = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            suggestions.add(buf.readUtf(MAX_TEXT_LENGTH));
            tooltips.add(buf.readUtf(MAX_TEXT_LENGTH));
        }
        return new SuggestionsResponsePacket(requestId, start, end, suggestions, tooltips);
    }

    public static void handle(SuggestionsResponsePacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT,
                () -> () -> ClientHooks.handleSuggestionsResponse(
                        msg.requestId, msg.start, msg.end, msg.suggestions, msg.tooltips
                )
        ));
        ctx.setPacketHandled(true);
    }
}
