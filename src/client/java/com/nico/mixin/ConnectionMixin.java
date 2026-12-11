package com.nico.mixin;

import com.nico.client.dungeon.SecretDispatcher;
import com.nico.client.dailies.DailyAutoCompletion;
import com.nico.client.dailies.DailyPlannerFeature;
import com.nico.client.history.SkyblockHistoryFeature;
import com.nico.client.lag.DungeonRunPacketDetector;
import com.nico.client.lag.LagMonitorService;
import com.nico.client.party.PartySafety;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Connection.class, priority = 100)
public abstract class ConnectionMixin {

    @Inject(method = "sendPacket", at = @At("HEAD"), cancellable = true, require = 1, order = 900)
    private void nsm$sendPacket(
            Packet<?> packet,
            ChannelFutureListener listener,
            boolean flush,
            CallbackInfo ci
    ) {
        if (packet instanceof ServerboundChatCommandPacket chatCommandPacket
                && PartySafety.interceptOutgoingCommand(chatCommandPacket.command())) {
            ci.cancel();
            return;
        }

        if (packet instanceof ServerboundChatPacket) {
            SkyblockHistoryFeature.onOutgoingChat();
        }

        if (packet instanceof ServerboundPlayerActionPacket actionPacket
                && actionPacket.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) {
            runOnClientThread(() -> SkyblockHistoryFeature.onBlockBreakAttempt(actionPacket.getPos()));
        }

        if (packet instanceof ServerboundUseItemOnPacket useItemOnPacket) {
            runOnClientThread(() -> {
                SecretDispatcher.onSend(useItemOnPacket);
            });
        }
    }

    @Inject(
            method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",
            at = @At("HEAD"),
            require = 0,
            order = 900
    )
    private void nsm$receivePacket(
            ChannelHandlerContext context,
            Packet<?> packet,
            CallbackInfo ci
    ) {
        LagMonitorService.getInstance().onInboundPacket(packet);

        // Confirm harvesting only when Hypixel sends an authoritative state update.
        if (packet instanceof ClientboundBlockUpdatePacket blockUpdate) {
            runOnClientThread(() -> SkyblockHistoryFeature.onServerBlockUpdate(
                    blockUpdate.getPos(), blockUpdate.getBlockState()));
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket sectionUpdate) {
            runOnClientThread(() -> sectionUpdate.runUpdates(
                    SkyblockHistoryFeature::onServerBlockUpdate));
        }

        if (packet instanceof ClientboundSystemChatPacket systemChatPacket) {
            PartySafety.onSystemChat(systemChatPacket.content());
        }

        runOnClientThread(() -> {
            // Process only server-originated messages; GAME chat callbacks can also
            // contain mod/system messages and are unsuitable as completion evidence.
            if (packet instanceof ClientboundSystemChatPacket chatPacket) {
                DailyPlannerFeature.onServerText(chatPacket.overlay() ? DailyAutoCompletion.Source.ACTION_BAR
                        : DailyAutoCompletion.Source.CHAT, chatPacket.content());
            } else if (packet instanceof ClientboundSetTitleTextPacket titlePacket) {
                DailyPlannerFeature.onServerText(DailyAutoCompletion.Source.TITLE, titlePacket.text());
            } else if (packet instanceof ClientboundSetSubtitleTextPacket subtitlePacket) {
                DailyPlannerFeature.onServerText(DailyAutoCompletion.Source.SUBTITLE, subtitlePacket.text());
            } else if (packet instanceof ClientboundSetActionBarTextPacket actionBarPacket) {
                DailyPlannerFeature.onServerText(DailyAutoCompletion.Source.ACTION_BAR, actionBarPacket.text());
            }
            DungeonRunPacketDetector.handle(packet);

            if (packet instanceof ClientboundSystemChatPacket
                    || packet instanceof ClientboundDamageEventPacket) {

                SecretDispatcher.onReceive(packet);
            }
        });
    }

    private static void runOnClientThread(Runnable runnable) {
        Minecraft mc = Minecraft.getInstance();

        if (mc.isSameThread()) {
            runnable.run();
        } else {
            mc.execute(runnable);
        }
    }
}
