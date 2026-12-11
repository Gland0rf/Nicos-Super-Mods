package com.nico.mixin;

import com.nico.client.dailies.DailyAutoCompletion;
import com.nico.client.dailies.DailyPlannerFeature;
import com.nico.client.dungeon.SecretDispatcher;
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
            runOnClientThread(SkyblockHistoryFeature::onOutgoingChat);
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

        if (packet instanceof ClientboundSystemChatPacket systemChatPacket) {
            PartySafety.onSystemChat(systemChatPacket.content());
        }

        runOnClientThread(() -> {
            if (packet instanceof ClientboundSystemChatPacket chat) {
                if (!chat.overlay()) SkyblockHistoryFeature.onServerChat(chat.content());
                DailyPlannerFeature.onServerText(chat.overlay() ? DailyAutoCompletion.Source.ACTION_BAR
                        : DailyAutoCompletion.Source.CHAT, chat.content());
            } else if (packet instanceof ClientboundSetTitleTextPacket title) {
                DailyPlannerFeature.onServerText(DailyAutoCompletion.Source.TITLE, title.text());
            } else if (packet instanceof ClientboundSetSubtitleTextPacket subtitle) {
                DailyPlannerFeature.onServerText(DailyAutoCompletion.Source.SUBTITLE, subtitle.text());
            } else if (packet instanceof ClientboundSetActionBarTextPacket actionBar) {
                DailyPlannerFeature.onServerText(DailyAutoCompletion.Source.ACTION_BAR, actionBar.text());
            } else if (packet instanceof ClientboundBlockUpdatePacket update) {
                SkyblockHistoryFeature.onServerBlockUpdate(update.getPos(), update.getBlockState());
            } else if (packet instanceof ClientboundSectionBlocksUpdatePacket updates) {
                updates.runUpdates(SkyblockHistoryFeature::onServerBlockUpdate);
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
