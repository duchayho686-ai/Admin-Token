package com.admintoken.network;

import com.admintoken.item.AdminTokenItem;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.Message;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestion;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public class RequestSuggestionsPacket {
    public static final int MAX_SUGGESTIONS = 120;
    private static final int MAX_TEXT_LENGTH = 128;

    private final int requestId;
    private final String input;
    private final int cursor;
    private final InteractionHand hand;

    public RequestSuggestionsPacket(int requestId, String input, int cursor, InteractionHand hand) {
        this.requestId = requestId;
        this.input = input == null ? "" : input;
        this.cursor = cursor;
        this.hand = hand;
    }

    public static void encode(RequestSuggestionsPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.requestId);
        buf.writeUtf(msg.input, ExecuteCommandPacket.MAX_COMMAND_LENGTH);
        buf.writeVarInt(msg.cursor);
        buf.writeEnum(msg.hand);
    }

    public static RequestSuggestionsPacket decode(FriendlyByteBuf buf) {
        int requestId = buf.readVarInt();
        String input = buf.readUtf(ExecuteCommandPacket.MAX_COMMAND_LENGTH);
        int cursor = buf.readVarInt();
        InteractionHand hand = buf.readEnum(InteractionHand.class);
        return new RequestSuggestionsPacket(requestId, input, cursor, hand);
    }

    public static void handle(RequestSuggestionsPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null) {
                return;
            }
            MinecraftServer server = player.getServer();
            if (server == null) {
                return;
            }

            // Verify player actually holds an Admin Token before leaking OP-level command tree
            ItemStack held = player.getItemInHand(msg.hand);
            if (!(held.getItem() instanceof AdminTokenItem)) {
                InteractionHand other = msg.hand == InteractionHand.MAIN_HAND
                        ? InteractionHand.OFF_HAND
                        : InteractionHand.MAIN_HAND;
                held = player.getItemInHand(other);
            }
            if (!(held.getItem() instanceof AdminTokenItem)) {
                return;
            }

            String raw = msg.input;
            int offset = 0;
            if (raw.startsWith("/")) {
                offset = 1;
                raw = raw.substring(1);
            }
            final int finalOffset = offset;
            final String commandInput = raw;
            int clampedCursor = Mth.clamp(msg.cursor - offset, 0, commandInput.length());

            CommandSourceStack source = player.createCommandSourceStack().withPermission(4);
            CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
            ParseResults<CommandSourceStack> parseResults = dispatcher.parse(commandInput, source);

            dispatcher.getCompletionSuggestions(parseResults, clampedCursor).thenAccept(suggestions -> {
                List<Suggestion> list = suggestions.getList();
                int count = Math.min(list.size(), MAX_SUGGESTIONS);
                List<String> texts = new ArrayList<>(count);
                List<String> tooltips = new ArrayList<>(count);

                for (int i = 0; i < count; i++) {
                    Suggestion s = list.get(i);
                    String text = s.getText();
                    if (text.length() > MAX_TEXT_LENGTH) {
                        text = text.substring(0, MAX_TEXT_LENGTH);
                    }
                    texts.add(text);

                    Message tip = s.getTooltip();
                    String tipStr = tip == null ? "" : tip.getString();
                    if (tipStr.length() > MAX_TEXT_LENGTH) {
                        tipStr = tipStr.substring(0, MAX_TEXT_LENGTH);
                    }
                    tooltips.add(tipStr);
                }

                int start = suggestions.getRange().getStart() + finalOffset;
                int end = suggestions.getRange().getEnd() + finalOffset;

                SuggestionsResponsePacket response = new SuggestionsResponsePacket(
                        msg.requestId, start, end, texts, tooltips
                );
                server.execute(() -> {
                    if (!player.hasDisconnected()) {
                        NetworkHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), response);
                    }
                });
            });
        });
        ctx.setPacketHandled(true);
    }
}
