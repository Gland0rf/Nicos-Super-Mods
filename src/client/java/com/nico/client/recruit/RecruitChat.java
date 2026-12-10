package com.nico.client.recruit;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/** One compact result message; statistics live in hover text. */
public final class RecruitChat {
    public static final int PAGE_SIZE = 5;

    private RecruitChat() { }

    public static int pages(RecruitScanner.Result result) {
        return Math.max(1, (result.matches().size() + PAGE_SIZE - 1) / PAGE_SIZE);
    }

    public static Component page(RecruitScanner.Result result, int page) {
        if (page < 1 || page > pages(result)) throw new IllegalArgumentException("Invalid results page");
        MutableComponent message = Component.empty();
        if (result.stoppedStatus() != null) {
            message.append(text(result.stoppedStatus() == 429 ? "Rate limited; try later. " : "Key rejected; /nsm recruit key. ",
                    ChatFormatting.RED));
        }
        Component details = text("Checked " + result.checked() + "/" + result.total() + " players\n"
                + result.filtered() + " filtered; " + result.unavailable() + " missing/private; " + result.failed() + " failed.", ChatFormatting.GRAY);
        message.append(text(result.matches().isEmpty() ? "No matches" : result.matches().size() + " matches", ChatFormatting.GOLD)
                .withStyle(style -> style.withHoverEvent(new HoverEvent.ShowText(details))));
        if (!result.matches().isEmpty()) {
            message.append(text(": ", ChatFormatting.GRAY));
            int start = (page - 1) * PAGE_SIZE;
            int end = Math.min(start + PAGE_SIZE, result.matches().size());
            for (int i = start; i < end; i++) {
                if (i > start) message.append(text(", ", ChatFormatting.DARK_GRAY));
                RecruitScanner.Match match = result.matches().get(i);
                message.append(text(match.name(), "ironman".equals(match.mode()) ? ChatFormatting.YELLOW : ChatFormatting.GREEN)
                        .withStyle(style -> style.withHoverEvent(new HoverEvent.ShowText(matchDetails(match)))));
            }
            if (pages(result) > 1) {
                int next = page < pages(result) ? page + 1 : 1;
                message.append(text(" [" + page + "/" + pages(result) + "] /nsm recruit results " + next, ChatFormatting.AQUA));
            } else {
                message.append(text(" (hover for stats)", ChatFormatting.DARK_GRAY));
            }
        } else {
            message.append(text(" (hover for details)", ChatFormatting.DARK_GRAY));
        }
        return message;
    }

    private static Component matchDetails(RecruitScanner.Match match) {
        MutableComponent details = text(match.name(), ChatFormatting.GREEN)
                .append(text(match.profileName() == null ? " - Profile unchecked" : " - " + match.profileName() + " (" + match.mode() + ")", ChatFormatting.GRAY));
        stat(details, "SB level", match.level());
        if (match.profileName() != null) {
            stat(details, "MP", match.magicalPower());
            stat(details, "Catacombs", match.catacombs());
            stat(details, "Slayer XP", match.slayer());
        }
        details.append(text(match.guildless() ? "\nGuildless" : "\nGuild unchecked", ChatFormatting.GRAY));
        return details;
    }

    private static void stat(MutableComponent details, String label, Double value) {
        details.append(text("\n" + label + ": ", ChatFormatting.GRAY))
                .append(text(RecruitScanner.format(value), value == null ? ChatFormatting.DARK_GRAY : ChatFormatting.AQUA));
    }

    private static MutableComponent text(String message, ChatFormatting color) {
        return Component.literal(message).withStyle(color);
    }
}
