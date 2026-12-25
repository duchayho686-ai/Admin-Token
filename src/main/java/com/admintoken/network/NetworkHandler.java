package com.admintoken.network;

import com.admintoken.AdminTokenMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

public class NetworkHandler {
    private static final String PROTOCOL_VERSION = "2";

    public static final SimpleChannel INSTANCE = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(AdminTokenMod.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    private static int packetId = 0;

    public static void register() {
        INSTANCE.registerMessage(
                packetId++,
                ExecuteCommandPacket.class,
                ExecuteCommandPacket::encode,
                ExecuteCommandPacket::decode,
                ExecuteCommandPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER)
        );
        INSTANCE.registerMessage(
                packetId++,
                RequestSuggestionsPacket.class,
                RequestSuggestionsPacket::encode,
                RequestSuggestionsPacket::decode,
                RequestSuggestionsPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER)
        );
        INSTANCE.registerMessage(
                packetId++,
                SuggestionsResponsePacket.class,
                SuggestionsResponsePacket::encode,
                SuggestionsResponsePacket::decode,
                SuggestionsResponsePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
    }

    public static void sendToServer(Object message) {
        INSTANCE.sendToServer(message);
    }
}
