package com.admintoken.network;

import com.admintoken.AdminTokenMod;
import com.admintoken.item.AdminTokenItem;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class ExecuteCommandPacket {
    public static final int MAX_COMMAND_LENGTH = 1024;

    private final String command;
    private final InteractionHand hand;

    public ExecuteCommandPacket(String command, InteractionHand hand) {
        this.command = command;
        this.hand = hand;
    }

    public static void encode(ExecuteCommandPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.command, MAX_COMMAND_LENGTH);
        buf.writeEnum(msg.hand);
    }

    public static ExecuteCommandPacket decode(FriendlyByteBuf buf) {
        String cmd = buf.readUtf(MAX_COMMAND_LENGTH);
        InteractionHand hand = buf.readEnum(InteractionHand.class);
        return new ExecuteCommandPacket(cmd, hand);
    }

    public static void handle(ExecuteCommandPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> {
            ServerPlayer player = ctx.getSender();
            if (player == null) {
                return;
            }

            String cleaned = msg.command == null ? "" : msg.command.trim();
            if (cleaned.startsWith("/")) {
                cleaned = cleaned.substring(1).trim();
            }

            if (cleaned.isEmpty()) {
                player.sendSystemMessage(
                        Component.translatable("message.admintoken.empty_command")
                                .withStyle(ChatFormatting.RED)
                );
                return;
            }

            ItemStack heldStack = player.getItemInHand(msg.hand);
            if (!(heldStack.getItem() instanceof AdminTokenItem)) {
                // Fallback: check the other hand in case the player swapped slots
                InteractionHand otherHand = msg.hand == InteractionHand.MAIN_HAND
                        ? InteractionHand.OFF_HAND
                        : InteractionHand.MAIN_HAND;
                heldStack = player.getItemInHand(otherHand);
            }

            if (!(heldStack.getItem() instanceof AdminTokenItem)) {
                player.sendSystemMessage(
                        Component.translatable("message.admintoken.no_token")
                                .withStyle(ChatFormatting.RED)
                );
                return;
            }

            MinecraftServer server = player.getServer();
            if (server == null) {
                return;
            }

            // Consume 1 Admin Token unless the player is in Creative mode
            if (!player.getAbilities().instabuild) {
                heldStack.shrink(1);
            }

            AdminTokenMod.LOGGER.info("Player {} used an Admin Token to run command: /{}",
                    player.getGameProfile().getName(), cleaned);

            // Elevate command source to permission level 4 (OP) so it works without cheats or in Hardcore
            CommandSourceStack source = player.createCommandSourceStack().withPermission(4);
            server.getCommands().performPrefixedCommand(source, cleaned);

            player.level().playSound(
                    null,
                    player.getX(),
                    player.getY(),
                    player.getZ(),
                    SoundEvents.AMETHYST_BLOCK_CHIME,
                    SoundSource.PLAYERS,
                    1.0F,
                    1.2F
            );
        });
        ctx.setPacketHandled(true);
    }
}
