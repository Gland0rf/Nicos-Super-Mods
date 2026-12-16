package com.nico.client.configuration;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.notenoughupdates.moulconfig.platform.ModernKeybindHelper;
import org.lwjgl.sdl.SDLScancode;

final class WikiShortcutMigration {
    private WikiShortcutMigration() {
    }

    static void migrate(JsonObject settings) {
        JsonElement legacyShortcut = settings.get("wikiShortcut");
        if (settings.has("wikiShortcutSdl") || legacyShortcut == null || !legacyShortcut.isJsonPrimitive()) {
            return;
        }

        try {
            int glfwCode = Integer.parseInt(legacyShortcut.getAsString());
            settings.addProperty("wikiShortcutSdl", fromGlfw(glfwCode));
        } catch (NumberFormatException ignored) {
            // A malformed binding falls back to the default without discarding the other settings.
        }
    }

    private static int fromGlfw(int code) {
        if (code >= 0 && code <= 7) {
            int button = switch (code) {
                case 0 -> InputConstants.MOUSE_BUTTON_LEFT;
                case 1 -> InputConstants.MOUSE_BUTTON_RIGHT;
                case 2 -> InputConstants.MOUSE_BUTTON_MIDDLE;
                default -> code + 1;
            };
            return ModernKeybindHelper.getMouseButtonKeyCode(button);
        }

        // Letters, digits 1–9, F1–F12, F13–F24, and keypad 1–9 have contiguous codes in both formats.
        if (code >= 'A' && code <= 'Z') return InputConstants.KEY_A + code - 'A';
        if (code >= '1' && code <= '9') return InputConstants.KEY_1 + code - '1';
        if (code >= 290 && code <= 301) return InputConstants.KEY_F1 + code - 290;
        if (code >= 302 && code <= 313) return InputConstants.KEY_F13 + code - 302;
        if (code >= 321 && code <= 329) return InputConstants.KEY_NUMPAD1 + code - 321;

        return switch (code) {
            case ' ' -> InputConstants.KEY_SPACE;
            case '\'' -> InputConstants.KEY_APOSTROPHE;
            case ',' -> InputConstants.KEY_COMMA;
            case '-' -> InputConstants.KEY_MINUS;
            case '.' -> InputConstants.KEY_PERIOD;
            case '/' -> InputConstants.KEY_SLASH;
            case '0' -> InputConstants.KEY_0;
            case ';' -> InputConstants.KEY_SEMICOLON;
            case '=' -> InputConstants.KEY_EQUALS;
            case '[' -> InputConstants.KEY_LBRACKET;
            case '\\' -> InputConstants.KEY_BACKSLASH;
            case ']' -> InputConstants.KEY_RBRACKET;
            case '`' -> InputConstants.KEY_GRAVE;
            case 161 -> InputConstants.getKey("key.keyboard.world.1").getValue();
            case 162 -> InputConstants.getKey("key.keyboard.world.2").getValue();
            case 256 -> InputConstants.KEY_ESCAPE;
            case 257 -> InputConstants.KEY_RETURN;
            case 258 -> InputConstants.KEY_TAB;
            case 259 -> InputConstants.KEY_BACKSPACE;
            case 260 -> InputConstants.KEY_INSERT;
            case 261 -> InputConstants.KEY_DELETE;
            case 262 -> InputConstants.KEY_RIGHT;
            case 263 -> InputConstants.KEY_LEFT;
            case 264 -> InputConstants.KEY_DOWN;
            case 265 -> InputConstants.KEY_UP;
            case 266 -> InputConstants.KEY_PAGEUP;
            case 267 -> InputConstants.KEY_PAGEDOWN;
            case 268 -> InputConstants.KEY_HOME;
            case 269 -> InputConstants.KEY_END;
            case 280 -> InputConstants.KEY_CAPSLOCK;
            case 281 -> InputConstants.KEY_SCROLLLOCK;
            case 282 -> InputConstants.KEY_NUMLOCK;
            case 283 -> InputConstants.KEY_PRINTSCREEN;
            case 284 -> InputConstants.KEY_PAUSE;
            case 320 -> InputConstants.KEY_NUMPAD0;
            case 330 -> SDLScancode.SDL_SCANCODE_KP_PERIOD;
            case 331 -> SDLScancode.SDL_SCANCODE_KP_DIVIDE;
            case 332 -> InputConstants.KEY_MULTIPLY;
            case 333 -> SDLScancode.SDL_SCANCODE_KP_MINUS;
            case 334 -> InputConstants.KEY_ADD;
            case 335 -> InputConstants.KEY_NUMPADENTER;
            case 336 -> InputConstants.KEY_NUMPADEQUALS;
            case 340 -> InputConstants.KEY_LSHIFT;
            case 341 -> InputConstants.KEY_LCONTROL;
            case 342 -> InputConstants.KEY_LALT;
            case 343 -> InputConstants.KEY_LGUI;
            case 344 -> InputConstants.KEY_RSHIFT;
            case 345 -> InputConstants.KEY_RCONTROL;
            case 346 -> InputConstants.KEY_RALT;
            case 347 -> InputConstants.KEY_RGUI;
            case 348 -> InputConstants.getKey("key.keyboard.menu").getValue();
            default -> InputConstants.UNKNOWN.getValue();
        };
    }
}
