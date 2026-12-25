package com.admintoken.client;

import com.admintoken.network.ExecuteCommandPacket;
import com.admintoken.network.NetworkHandler;
import com.admintoken.network.RequestSuggestionsPacket;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class AdminTokenScreen extends Screen {
    // Outer CRT television chassis dimensions (inner screen stays 372x194)
    private static final int BEZEL_WIDTH = 420;
    private static final int BEZEL_HEIGHT = 250;
    // Inner phosphor screen inset
    private static final int SCREEN_PAD_X = 24;
    private static final int SCREEN_PAD_TOP = 20;
    private static final int SCREEN_PAD_BOTTOM = 36;

    // Fallout 4 RobCo phosphor green palette
    private static final int PHOSPHOR_BRIGHT = 0x33FF77;
    private static final int PHOSPHOR_MAIN = 0x18E05C;
    private static final int PHOSPHOR_DIM = 0x0C7A32;
    private static final int PHOSPHOR_DARK = 0x052811;
    private static final int CRT_BG_TOP = 0x041208;
    private static final int CRT_BG_BOT = 0x020A05;

    // Boot & close state constants
    private static final long BOOT_DURATION_MS = 2250L;
    private static final int CLOSE_NONE = 0;
    private static final int CLOSE_CANCEL = 1;
    private static final int CLOSE_EXECUTE = 2;

    // Autocomplete popup layout
    private static final int MAX_VISIBLE_SUGGESTIONS = 5;
    private static final int SUGGESTION_ROW_HEIGHT = 11;
    private static final int SUGGESTION_FOOTER_HEIGHT = 11;

    private final InteractionHand hand;

    private EditBox commandBox;
    private TerminalButton executeButton;
    private TerminalButton cancelButton;

    // Cached geometry for command console & popup hit-testing
    private int inputBoxLeft;
    private int inputBoxTop;
    private int inputBoxRight;
    private int inputBoxBottom;
    private int clearBtnLeft;
    private int clearBtnTop;
    private int clearBtnRight;
    private int clearBtnBottom;
    private int listBtnLeft;
    private int listBtnTop;
    private int listBtnRight;
    private int listBtnBottom;
    private int popupLeft;
    private int popupTop;
    private int popupRight;
    private int popupBottom;

    // Timing & animation state
    private long openTimeMs;
    private long lastFrameMs;
    private long closeTimeMs;
    private long lastTypeTimeMs;
    private long bootFinishTimeMs;
    private boolean booting = true;
    private int closeMode = CLOSE_NONE;
    private boolean packetSent = false;
    private String lastExecutedPreview = "";

    // Server-assisted Brigadier command suggestion state
    private int nextRequestId = 1;
    private int activeRequestId = 0;
    private boolean suggestionsPending = false;
    private boolean suggestionsOpen = false;
    private boolean suppressResponder = false;
    private long pendingRequestAtMs = 0L;
    private String lastQueriedInput = "";
    private int lastQueriedCursor = -1;
    private int suggestStart = 0;
    private int suggestEnd = 0;
    private List<String> suggestions = Collections.emptyList();
    private List<String> suggestionTooltips = Collections.emptyList();
    private int selectedSuggestion = 0;
    private int suggestionScroll = 0;

    public AdminTokenScreen(InteractionHand hand) {
        super(Component.translatable("gui.admintoken.title"));
        this.hand = hand;
    }

    @Override
    protected void init() {
        super.init();

        long now = Util.getMillis();
        if (this.openTimeMs == 0L) {
            this.openTimeMs = now;
            this.lastFrameMs = now;
        }

        int centerX = this.width / 2;
        int bezelTop = (this.height - BEZEL_HEIGHT) / 2;
        int screenLeft = centerX - BEZEL_WIDTH / 2 + SCREEN_PAD_X;
        int screenRight = centerX + BEZEL_WIDTH / 2 - SCREEN_PAD_X;
        int screenTop = bezelTop + SCREEN_PAD_TOP;

        int textX = screenLeft + 10;
        this.inputBoxLeft = textX;
        this.inputBoxRight = screenRight - 10;
        this.inputBoxTop = screenTop + 88;
        this.inputBoxBottom = this.inputBoxTop + 28;

        this.clearBtnRight = this.inputBoxRight - 5;
        this.clearBtnLeft = this.clearBtnRight - 18;
        this.clearBtnTop = this.inputBoxTop + 6;
        this.clearBtnBottom = this.inputBoxBottom - 6;

        // Compact clickable [TAB] chip inside the CMD://INPUT top header strip
        int headerY = this.inputBoxTop - 11;
        this.listBtnLeft = this.inputBoxLeft + this.font.width(" CMD://INPUT ") + 5;
        this.listBtnRight = this.listBtnLeft + this.font.width("[LIST]") + 4;
        this.listBtnTop = headerY;
        this.listBtnBottom = this.inputBoxTop;

        // Popup anchors cleanly beneath the input box, fitting inside the CRT glass
        this.popupLeft = this.inputBoxLeft;
        this.popupRight = this.inputBoxRight;
        this.popupTop = this.inputBoxBottom + 1;
        this.popupBottom = this.popupTop;

        String existing = this.commandBox != null ? this.commandBox.getValue() : "";

        // EditBox sits cleanly between the inverted '>_ ' badge (32px) and the '[X]' clear button (26px)
        int inputX = this.inputBoxLeft + 36;
        int inputY = this.inputBoxTop + 10;
        int inputW = (this.clearBtnLeft - 6) - inputX;

        this.commandBox = new EditBox(
                this.font,
                inputX,
                inputY,
                inputW,
                14,
                Component.translatable("gui.admintoken.command_label")
        );
        this.commandBox.setBordered(false);
        this.commandBox.setMaxLength(ExecuteCommandPacket.MAX_COMMAND_LENGTH);
        this.commandBox.setTextColor(0xFF4BFF8C);
        this.commandBox.setTextColorUneditable(0xFF1A7A3C);
        this.commandBox.setHint(Component.literal("gamemode creative"));
        this.commandBox.setValue(existing);
        this.commandBox.setResponder(text -> {
            if (this.suppressResponder) {
                return;
            }
            this.lastTypeTimeMs = Util.getMillis();
            if (this.executeButton != null) {
                this.executeButton.active = !text.trim().isEmpty();
            }
            if (!this.booting) {
                if (text.isEmpty()) {
                    this.suggestionsOpen = false;
                    this.suggestions = Collections.emptyList();
                    this.suggestionTooltips = Collections.emptyList();
                    this.selectedSuggestion = 0;
                    this.suggestionScroll = 0;
                } else {
                    this.suggestionsOpen = true;
                    scheduleSuggestionRequest();
                }
            }
        });
        this.addRenderableWidget(this.commandBox);

        if (!this.booting) {
            this.setInitialFocus(this.commandBox);
            this.commandBox.setFocused(true);
        }

        int btnY = screenTop + 142;
        int btnW = 128;
        int btnH = 22;

        this.executeButton = new TerminalButton(
                centerX - btnW - 8,
                btnY,
                btnW,
                btnH,
                Component.literal("[ " + Component.translatable("gui.admintoken.execute").getString().toUpperCase() + " ]"),
                this::submitCommand,
                true
        );
        this.executeButton.active = !existing.trim().isEmpty();
        this.addRenderableWidget(this.executeButton);

        this.cancelButton = new TerminalButton(
                centerX + 8,
                btnY,
                btnW,
                btnH,
                Component.literal("[ " + Component.translatable("gui.admintoken.cancel").getString().toUpperCase() + " ]"),
                this::startCancelClose,
                false
        );
        this.addRenderableWidget(this.cancelButton);
    }

    private void finishBoot() {
        if (!this.booting) {
            return;
        }
        this.booting = false;
        this.bootFinishTimeMs = Util.getMillis();
        this.setFocused(this.commandBox);
        this.commandBox.setFocused(true);
    }

    private void scheduleSuggestionRequest() {
        this.suggestionsPending = true;
        this.pendingRequestAtMs = Util.getMillis() + 55L;
    }

    private void sendSuggestionRequestNow() {
        this.suggestionsPending = false;
        String value = this.commandBox.getValue();
        int cursor = this.commandBox.getCursorPosition();
        this.lastQueriedInput = value;
        this.lastQueriedCursor = cursor;
        int reqId = this.nextRequestId++;
        this.activeRequestId = reqId;
        NetworkHandler.sendToServer(new RequestSuggestionsPacket(reqId, value, cursor, this.hand));
    }

    public void applySuggestions(int requestId, int start, int end,
                                 List<String> list, List<String> tooltips) {
        if (requestId != this.activeRequestId) {
            return;
        }
        this.suggestStart = Mth.clamp(start, 0, this.commandBox.getValue().length());
        this.suggestEnd = Mth.clamp(end, this.suggestStart, this.commandBox.getValue().length());
        this.suggestions = new ArrayList<>(list);
        this.suggestionTooltips = new ArrayList<>(tooltips);
        this.selectedSuggestion = 0;
        this.suggestionScroll = 0;
    }

    private void acceptSelectedSuggestion() {
        if (this.suggestions.isEmpty()) {
            return;
        }
        String choice = this.suggestions.get(Mth.clamp(this.selectedSuggestion, 0, this.suggestions.size() - 1));
        String current = this.commandBox.getValue();
        int safeStart = Mth.clamp(this.suggestStart, 0, current.length());
        int safeEnd = Mth.clamp(this.suggestEnd, safeStart, current.length());

        String updated = current.substring(0, safeStart) + choice + current.substring(safeEnd);
        int newCursor = safeStart + choice.length();

        this.suppressResponder = true;
        this.commandBox.setValue(updated);
        this.commandBox.setCursorPosition(newCursor);
        this.suppressResponder = false;

        this.lastTypeTimeMs = Util.getMillis();
        if (this.executeButton != null) {
            this.executeButton.active = !updated.trim().isEmpty();
        }
        // Immediately query next-level suggestions (e.g. after completing a command name)
        this.suggestionsOpen = true;
        sendSuggestionRequestNow();
    }

    private void submitCommand() {
        if (this.closeMode != CLOSE_NONE) {
            return;
        }
        String cmd = this.commandBox.getValue().trim();
        if (cmd.isEmpty()) {
            return;
        }
        this.lastExecutedPreview = cmd.startsWith("/") ? cmd.substring(1).trim() : cmd;
        if (!this.packetSent) {
            NetworkHandler.sendToServer(new ExecuteCommandPacket(cmd, this.hand));
            this.packetSent = true;
        }
        this.suggestionsOpen = false;
        this.closeMode = CLOSE_EXECUTE;
        this.closeTimeMs = Util.getMillis();
    }

    private void startCancelClose() {
        if (this.closeMode != CLOSE_NONE) {
            return;
        }
        this.suggestionsOpen = false;
        this.closeMode = CLOSE_CANCEL;
        this.closeTimeMs = Util.getMillis();
    }

    @Override
    public void onClose() {
        if (this.closeMode == CLOSE_NONE) {
            startCancelClose();
        }
    }

    private void forceClose() {
        super.onClose();
    }

    private boolean isPopupVisible() {
        return !this.booting
                && this.closeMode == CLOSE_NONE
                && this.suggestionsOpen
                && !this.suggestions.isEmpty();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (isPopupVisible()) {
            int maxScroll = Math.max(0, this.suggestions.size() - MAX_VISIBLE_SUGGESTIONS);
            if (maxScroll > 0) {
                int step = delta > 0 ? -1 : 1;
                this.suggestionScroll = Mth.clamp(this.suggestionScroll + step, 0, maxScroll);
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.closeMode != CLOSE_NONE) {
            return true;
        }
        if (this.booting) {
            finishBoot();
            return true;
        }
        if (button == 0) {
            // 1. Suggestion dropdown item click
            if (isPopupVisible()
                    && mouseX >= this.popupLeft && mouseX <= this.popupRight
                    && mouseY >= this.popupTop && mouseY <= this.popupBottom) {
                int listBottom = this.popupBottom - SUGGESTION_FOOTER_HEIGHT;
                if (mouseY >= this.popupTop + 2 && mouseY < listBottom) {
                    int row = (int) ((mouseY - (this.popupTop + 2)) / SUGGESTION_ROW_HEIGHT);
                    int idx = this.suggestionScroll + row;
                    if (row >= 0 && row < MAX_VISIBLE_SUGGESTIONS && idx >= 0 && idx < this.suggestions.size()) {
                        this.selectedSuggestion = idx;
                        acceptSelectedSuggestion();
                        this.commandBox.setFocused(true);
                        this.setFocused(this.commandBox);
                    }
                }
                return true;
            }

            // 2. [LIST] toggle button inside CMD://INPUT header
            if (mouseX >= this.listBtnLeft && mouseX <= this.listBtnRight
                    && mouseY >= this.listBtnTop && mouseY <= this.listBtnBottom) {
                this.commandBox.setFocused(true);
                this.setFocused(this.commandBox);
                if (this.suggestionsOpen && !this.suggestions.isEmpty()) {
                    this.suggestionsOpen = false;
                } else {
                    this.suggestionsOpen = true;
                    sendSuggestionRequestNow();
                }
                return true;
            }

            // 3. Inline [X] clear button
            boolean hasText = !this.commandBox.getValue().isEmpty();
            if (hasText
                    && mouseX >= this.clearBtnLeft && mouseX <= this.clearBtnRight
                    && mouseY >= this.clearBtnTop && mouseY <= this.clearBtnBottom) {
                this.commandBox.setValue("");
                this.suggestionsOpen = false;
                this.suggestions = Collections.emptyList();
                this.commandBox.setFocused(true);
                this.setFocused(this.commandBox);
                return true;
            }

            // 4. Clicking anywhere on the redesigned command tray focuses the EditBox
            if (mouseX >= this.inputBoxLeft && mouseX <= this.inputBoxRight
                    && mouseY >= this.inputBoxTop && mouseY <= this.inputBoxBottom) {
                this.commandBox.setFocused(true);
                this.setFocused(this.commandBox);
                super.mouseClicked(mouseX, mouseY, button);
                return true;
            }

            // Clicking outside closes the popup cleanly
            if (this.suggestionsOpen) {
                this.suggestionsOpen = false;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.closeMode != CLOSE_NONE) {
            return true;
        }
        if (this.booting) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                startCancelClose();
            } else {
                finishBoot();
            }
            return true;
        }

        // Autocomplete keyboard navigation
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            if (!this.suggestionsOpen || this.suggestions.isEmpty()) {
                this.suggestionsOpen = true;
                sendSuggestionRequestNow();
            } else {
                acceptSelectedSuggestion();
            }
            return true;
        }

        if (keyCode == GLFW.GLFW_KEY_DOWN && this.commandBox.isFocused()) {
            if (!this.suggestionsOpen || this.suggestions.isEmpty()) {
                this.suggestionsOpen = true;
                sendSuggestionRequestNow();
            } else {
                this.selectedSuggestion = (this.selectedSuggestion + 1) % this.suggestions.size();
                ensureSelectedVisible();
            }
            return true;
        }

        if (keyCode == GLFW.GLFW_KEY_UP && isPopupVisible()) {
            this.selectedSuggestion = (this.selectedSuggestion - 1 + this.suggestions.size()) % this.suggestions.size();
            ensureSelectedVisible();
            return true;
        }

        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (!this.commandBox.getValue().trim().isEmpty()) {
                submitCommand();
                return true;
            }
        }

        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (this.suggestionsOpen) {
                this.suggestionsOpen = false;
                return true;
            }
            startCancelClose();
            return true;
        }

        boolean handled = super.keyPressed(keyCode, scanCode, modifiers);
        if (handled && this.suggestionsOpen && (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_RIGHT
                || keyCode == GLFW.GLFW_KEY_HOME || keyCode == GLFW.GLFW_KEY_END)) {
            if (this.commandBox.getCursorPosition() != this.lastQueriedCursor) {
                scheduleSuggestionRequest();
            }
        }
        return handled;
    }

    private void ensureSelectedVisible() {
        if (this.selectedSuggestion < this.suggestionScroll) {
            this.suggestionScroll = this.selectedSuggestion;
        } else if (this.selectedSuggestion >= this.suggestionScroll + MAX_VISIBLE_SUGGESTIONS) {
            this.suggestionScroll = this.selectedSuggestion - MAX_VISIBLE_SUGGESTIONS + 1;
        }
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        float dt = Mth.clamp((now - this.lastFrameMs) / 1000.0F, 0.0F, 0.05F);
        this.lastFrameMs = now;
        float elapsed = (now - this.openTimeMs) / 1000.0F;

        // Auto-finish Windows-style boot sequence
        if (this.booting && (now - this.openTimeMs) >= BOOT_DURATION_MS) {
            finishBoot();
        }

        // Flush debounced suggestion request
        if (!this.booting && this.suggestionsPending && now >= this.pendingRequestAtMs) {
            sendSuggestionRequestNow();
        }

        // Backdrop fade
        float bgAlpha = Mth.clamp(elapsed / 0.18F, 0.0F, 1.0F);
        if (this.closeMode == CLOSE_CANCEL) {
            float ct = Mth.clamp((now - this.closeTimeMs) / 220.0F, 0.0F, 1.0F);
            bgAlpha = 1.0F - ct;
        } else if (this.closeMode == CLOSE_EXECUTE) {
            float ct = Mth.clamp((now - this.closeTimeMs) / 420.0F, 0.0F, 1.0F);
            bgAlpha = 1.0F - ct * ct;
        }

        guiGraphics.fill(0, 0, this.width, this.height, ((int) (0xBF * bgAlpha) << 24) | 0x020804);

        int centerX = this.width / 2;
        int centerY = this.height / 2;
        int bezelLeft = centerX - BEZEL_WIDTH / 2;
        int bezelTop = centerY - BEZEL_HEIGHT / 2;
        int bezelRight = bezelLeft + BEZEL_WIDTH;
        int bezelBottom = bezelTop + BEZEL_HEIGHT;

        int screenLeft = bezelLeft + SCREEN_PAD_X;
        int screenTop = bezelTop + SCREEN_PAD_TOP;
        int screenRight = bezelRight - SCREEN_PAD_X;
        int screenBottom = bezelBottom - SCREEN_PAD_BOTTOM;

        // CRT TV Power-On / Power-Off animation values
        float screenScaleX = 1.0F;
        float screenScaleY = 1.0F;
        float contentAlpha = 1.0F;
        float flashOverlay = 0.0F;

        if (elapsed < 0.28F) {
            float t = elapsed / 0.28F;
            screenScaleX = Mth.lerp(Math.min(1.0F, t * 2.2F), 0.12F, 1.0F);
            float yPhase = Mth.clamp((t - 0.18F) / 0.82F, 0.0F, 1.0F);
            screenScaleY = Mth.lerp(easeOutCubic(yPhase), 0.03F, 1.0F);
            contentAlpha = Mth.clamp((t - 0.35F) / 0.65F, 0.0F, 1.0F);
            flashOverlay = (1.0F - t) * 0.55F;
        }

        if (this.closeMode == CLOSE_CANCEL) {
            float ct = Mth.clamp((now - this.closeTimeMs) / 220.0F, 0.0F, 1.0F);
            float yPhase = Mth.clamp(ct / 0.65F, 0.0F, 1.0F);
            float xPhase = Mth.clamp((ct - 0.55F) / 0.45F, 0.0F, 1.0F);
            screenScaleY = Mth.lerp(yPhase * yPhase, 1.0F, 0.025F);
            screenScaleX = Mth.lerp(xPhase, 1.0F, 0.08F);
            contentAlpha = 1.0F - yPhase;
            flashOverlay = yPhase * 0.85F;
            if (ct >= 1.0F) {
                forceClose();
                return;
            }
        } else if (this.closeMode == CLOSE_EXECUTE) {
            float ct = Mth.clamp((now - this.closeTimeMs) / 420.0F, 0.0F, 1.0F);
            if (ct < 0.48F) {
                flashOverlay = (1.0F - ct / 0.48F) * 0.45F;
            } else {
                float offT = (ct - 0.48F) / 0.52F;
                float yPhase = Mth.clamp(offT / 0.68F, 0.0F, 1.0F);
                float xPhase = Mth.clamp((offT - 0.58F) / 0.42F, 0.0F, 1.0F);
                screenScaleY = Mth.lerp(yPhase * yPhase, 1.0F, 0.025F);
                screenScaleX = Mth.lerp(xPhase, 1.0F, 0.08F);
                contentAlpha = 1.0F - yPhase;
                flashOverlay = yPhase * 0.85F;
            }
            if (ct >= 1.0F) {
                forceClose();
                return;
            }
        }

        // Draw thick weathered retro CRT TV outer bezel
        drawCrtBezel(guiGraphics, bezelLeft, bezelTop, bezelRight, bezelBottom,
                screenLeft, screenTop, screenRight, screenBottom, elapsed, bgAlpha);

        // Inner recessed dark rubber gasket hugging the CRT glass tube
        guiGraphics.fill(screenLeft - 4, screenTop - 4, screenRight + 4, screenBottom + 4,
                withAlpha(0x0B0F0C, (int) (255 * bgAlpha)));
        guiGraphics.fill(screenLeft - 3, screenTop - 3, screenRight + 3, screenBottom + 3,
                withAlpha(0x050706, (int) (255 * bgAlpha)));
        guiGraphics.fill(screenLeft - 1, screenTop - 1, screenRight + 1, screenBottom + 1,
                withAlpha(0x010302, (int) (255 * bgAlpha)));
        guiGraphics.fill(screenLeft - 2, screenBottom + 1, screenRight + 2, screenBottom + 2,
                withAlpha(0x223326, (int) (180 * bgAlpha)));

        // Subtle phosphor ambient glow spilling onto gasket rim
        float flicker = 0.94F + 0.06F * Mth.sin(elapsed * 37.0F) * Mth.sin(elapsed * 11.3F);
        guiGraphics.fill(screenLeft - 3, screenTop - 3, screenRight + 3, screenBottom + 3,
                withAlpha(PHOSPHOR_MAIN, (int) (22 * flicker * contentAlpha)));

        // Scale transform for CRT screen contents (power on/off squish)
        PoseStack pose = guiGraphics.pose();
        pose.pushPose();
        int scx = (screenLeft + screenRight) / 2;
        int scy = (screenTop + screenBottom) / 2;
        pose.translate(scx, scy, 0.0F);
        pose.scale(screenScaleX, screenScaleY, 1.0F);
        pose.translate(-scx, -scy, 0.0F);

        // CRT phosphor screen background gradient
        guiGraphics.fillGradient(
                screenLeft, screenTop, screenRight, screenBottom,
                withAlpha(CRT_BG_TOP, (int) (250 * bgAlpha)),
                withAlpha(CRT_BG_BOT, (int) (252 * bgAlpha))
        );

        guiGraphics.fill(screenLeft, screenTop, screenRight, screenTop + 1,
                withAlpha(PHOSPHOR_DIM, (int) (140 * contentAlpha)));
        guiGraphics.fill(screenLeft, screenBottom - 1, screenRight, screenBottom,
                withAlpha(PHOSPHOR_DIM, (int) (120 * contentAlpha)));

        if (this.booting) {
            renderBootScreen(guiGraphics, screenLeft, screenTop, screenRight, screenBottom, elapsed, flicker, contentAlpha);
        } else {
            float postBootElapsed = Math.max(0.0F, (now - this.bootFinishTimeMs) / 1000.0F);
            float fadeIn = Mth.clamp(postBootElapsed / 0.22F, 0.0F, 1.0F);
            float uiAlpha = contentAlpha * fadeIn;

            renderTerminalContent(guiGraphics, mouseX, mouseY, partialTick, now, elapsed, postBootElapsed, dt, flicker, uiAlpha);
        }

        // Horizontal CRT scanlines overlay
        int scanAlpha = (int) (46 * contentAlpha);
        if (scanAlpha > 0) {
            for (int y = screenTop; y < screenBottom; y += 2) {
                guiGraphics.fill(screenLeft, y, screenRight, y + 1, (scanAlpha << 24));
            }
        }

        // Sweeping phosphor refresh bar
        float barProgress = (elapsed * 0.42F) % 1.0F;
        int barY = screenTop + (int) (barProgress * (screenBottom - screenTop - 16));
        guiGraphics.fillGradient(
                screenLeft, barY, screenRight, barY + 16,
                withAlpha(PHOSPHOR_BRIGHT, 0),
                withAlpha(PHOSPHOR_BRIGHT, (int) (34 * contentAlpha))
        );

        // Power-on / Power-off / Execute phosphor flash
        if (flashOverlay > 0.01F) {
            guiGraphics.fill(screenLeft, screenTop, screenRight, screenBottom,
                    withAlpha(0xA6FFC2, (int) (flashOverlay * 220.0F)));
        }

        // Curved CRT glass corners, diagonal reflection sheen, dust specks & faint corner hairline crack
        drawGlassEffects(guiGraphics, screenLeft, screenTop, screenRight, screenBottom, bgAlpha, contentAlpha);

        pose.popPose();
    }

    private void renderBootScreen(GuiGraphics guiGraphics, int sl, int st, int sr, int sb,
                                  float elapsed, float flicker, float alpha) {
        int cx = (sl + sr) / 2;
        int cy = (st + sb) / 2 - 14;
        float progress = Mth.clamp((elapsed * 1000.0F) / BOOT_DURATION_MS, 0.0F, 1.0F);

        // Fade out gently during final 160ms before transitioning into the terminal
        float exitFade = progress > 0.90F ? (1.0F - (progress - 0.90F) / 0.10F) : 1.0F;
        float a = alpha * exitFade;

        // 1. Iconic 4-pane Windows-style emblem adapted into glowing phosphor green
        float bob = Mth.sin(elapsed * 3.0F) * 1.2F;
        int logoCx = cx - 64;
        int logoCy = cy - 4 + Math.round(bob);

        // Soft emblem aura
        guiGraphics.fill(logoCx - 16, logoCy - 15, logoCx + 16, logoCy + 15,
                withAlpha(PHOSPHOR_MAIN, (int) (26 * flicker * a)));
        // 4 retro curved window panes
        drawWindowPane(guiGraphics, logoCx - 11, logoCy - 11, 9, 9, 0x33FF77, a * flicker);
        drawWindowPane(guiGraphics, logoCx + 1, logoCy - 10, 9, 9, 0x18E05C, a * flicker);
        drawWindowPane(guiGraphics, logoCx - 11, logoCy + 1, 9, 9, 0x18E05C, a * flicker);
        drawWindowPane(guiGraphics, logoCx + 1, logoCy + 2, 9, 9, 0x7AFFA6, a * flicker);

        // 2. OS Branding Title (Windows XP / 2000 boot lockup vibe)
        int titleX = logoCx + 20;
        guiGraphics.drawString(this.font, "RobCo", titleX, logoCy - 11,
                withAlpha(PHOSPHOR_MAIN, (int) (230 * a * flicker)), false);
        guiGraphics.drawString(this.font, "AdminOS", titleX, logoCy,
                withAlpha(PHOSPHOR_BRIGHT, (int) (255 * a * flicker)), true);
        guiGraphics.drawString(this.font, "OP-4", titleX + 44, logoCy,
                withAlpha(0xB8FFCE, (int) (220 * a * flicker)), false);
        guiGraphics.drawString(this.font, "v1.20.1 TERMLINK EDITION", titleX, logoCy + 11,
                withAlpha(PHOSPHOR_DIM, (int) (230 * a)), false);

        // 3. Classic Windows XP-style sliding phosphor loading bar
        int barW = 148;
        int barH = 12;
        int barL = cx - barW / 2;
        int barT = cy + 32;
        int barR = barL + barW;
        int barB = barT + barH;

        guiGraphics.fill(barL - 1, barT - 1, barR + 1, barB + 1, withAlpha(PHOSPHOR_MAIN, (int) (185 * a)));
        guiGraphics.fill(barL, barT, barR, barB, withAlpha(0x020C05, (int) (245 * a)));
        // Subtle inner top recess shadow
        guiGraphics.fill(barL, barT, barR, barT + 1, withAlpha(0x000000, (int) (170 * a)));

        // 3 glowing blocks gliding left-to-right across the recessed track
        float cycle = (elapsed * 1.15F) % 1.35F;
        int blockW = 10;
        int gap = 3;
        int headX = barL - 36 + Math.round((cycle / 1.35F) * (barW + 46));
        for (int i = 0; i < 3; i++) {
            int bx = headX + i * (blockW + gap);
            int cl = Math.max(barL + 2, bx);
            int cr = Math.min(barR - 2, bx + blockW);
            if (cr > cl) {
                int intensity = (i == 2) ? 255 : (i == 1 ? 215 : 165);
                guiGraphics.fillGradient(cl, barT + 2, cr, barB - 2,
                        withAlpha(0x9CFFC0, (int) (intensity * a * flicker)),
                        withAlpha(PHOSPHOR_MAIN, (int) (intensity * a * flicker)));
            }
        }

        // 4. Live BIOS/Kernel loading status line + percentage
        String stageText;
        if (progress < 0.28F) {
            stageText = "Starting Termlink BIOS...";
        } else if (progress < 0.58F) {
            stageText = "Loading OP-4 Kernel Modules...";
        } else if (progress < 0.86F) {
            stageText = "Syncing Brigadier Command Tree...";
        } else {
            stageText = "Access Granted. Ready.";
        }
        int pct = Math.min(100, Math.round(progress * 100.0F));
        String fullStatus = stageText + "  [" + pct + "%]";
        guiGraphics.drawCenteredString(this.font, fullStatus, cx, barB + 10,
                withAlpha(progress >= 0.86F ? PHOSPHOR_BRIGHT : PHOSPHOR_MAIN, (int) (225 * a)));

        // 5. Bottom classic copyright & skip prompt
        guiGraphics.drawString(this.font, "(C) ROBCO INDUSTRIES", sl + 10, sb - 13,
                withAlpha(PHOSPHOR_DIM, (int) (200 * a)), false);
        String skip = "ANY KEY: SKIP";
        guiGraphics.drawString(this.font, skip, sr - 10 - this.font.width(skip), sb - 13,
                withAlpha(PHOSPHOR_DIM, (int) (200 * a)), false);
    }

    private static void drawWindowPane(GuiGraphics guiGraphics, int x, int y, int w, int h, int color, float alpha) {
        guiGraphics.fillGradient(x, y, x + w, y + h,
                withAlpha(color, (int) (250 * alpha)),
                withAlpha(0x0D6B2E, (int) (220 * alpha)));
        guiGraphics.fill(x, y, x + w, y + 1, withAlpha(0xD8FFE6, (int) (145 * alpha)));
    }

    private void renderTerminalContent(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick,
                                       long now, float elapsed, float postBootElapsed, float dt,
                                       float flicker, float contentAlpha) {
        int centerX = this.width / 2;
        int bezelTop = (this.height - BEZEL_HEIGHT) / 2;
        int screenLeft = centerX - BEZEL_WIDTH / 2 + SCREEN_PAD_X;
        int screenRight = centerX + BEZEL_WIDTH / 2 - SCREEN_PAD_X;
        int screenTop = bezelTop + SCREEN_PAD_TOP;
        int screenBottom = screenTop + (BEZEL_HEIGHT - SCREEN_PAD_TOP - SCREEN_PAD_BOTTOM);

        int textX = screenLeft + 10;
        int mainColor = withAlpha(PHOSPHOR_BRIGHT, (int) (255 * flicker * contentAlpha));
        int midColor = withAlpha(PHOSPHOR_MAIN, (int) (235 * flicker * contentAlpha));
        int dimColor = withAlpha(PHOSPHOR_DIM, (int) (220 * contentAlpha));

        // Animated typewriter reveal right after boot screen exits
        String header1 = "ROBCO INDUSTRIES (TM) TERMLINK PROTOCOL";
        String header2 = "ADMIN TOKEN OS v1.20.1  [OP_LVL: 4]";
        String header3 = "MODE: SURVIVAL / HARDCORE OVERRIDE READY";

        int chars1 = Math.min(header1.length(), (int) (postBootElapsed * 150.0F));
        int chars2 = Math.min(header2.length(), (int) Math.max(0.0F, (postBootElapsed - 0.10F) * 150.0F));
        int chars3 = Math.min(header3.length(), (int) Math.max(0.0F, (postBootElapsed - 0.18F) * 160.0F));

        guiGraphics.drawString(this.font, header1.substring(0, chars1), textX, screenTop + 10, mainColor, false);
        guiGraphics.drawString(this.font, header2.substring(0, chars2), textX, screenTop + 21, midColor, false);
        guiGraphics.drawString(this.font, header3.substring(0, chars3), textX, screenTop + 32, dimColor, false);

        guiGraphics.drawString(this.font, "==============================================",
                textX, screenTop + 44, dimColor, false);

        // Prompt instruction
        String promptLabel = this.closeMode == CLOSE_EXECUTE
                ? ">> EXEC: /" + truncate(this.lastExecutedPreview, 34) + " [OK]"
                : Component.translatable("gui.admintoken.subtitle").getString();
        guiGraphics.drawString(this.font, promptLabel, textX, screenTop + 57,
                this.closeMode == CLOSE_EXECUTE ? mainColor : midColor, false);

        // Redesigned Fallout 4 CRT Command Input Console
        renderCommandConsole(guiGraphics, mouseX, mouseY, now, elapsed, flicker, contentAlpha);

        // Bottom inside-screen hints (hidden while suggestion dropdown footer is shown)
        if (!isPopupVisible()) {
            String keyHint = "ENTER:RUN  TAB:SUGGEST  ESC:EXIT";
            guiGraphics.drawString(this.font, keyHint, textX, screenBottom - 13, dimColor, false);

            String authBadge = "ROOT@OP4";
            guiGraphics.drawString(this.font, authBadge,
                    screenRight - 10 - this.font.width(authBadge),
                    screenBottom - 13, dimColor, false);
        }

        // Render widgets (EditBox + CRT buttons)
        this.executeButton.setState(contentAlpha, flicker, dt, elapsed);
        this.cancelButton.setState(contentAlpha, flicker, dt, elapsed);

        if (contentAlpha > 0.08F && this.closeMode == CLOSE_NONE) {
            super.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        // Inline ghost autocomplete hint right after the text inside EditBox
        renderInlineGhostHint(guiGraphics, contentAlpha);

        // Vanilla-style phosphor green command suggestion dropdown (rendered ABOVE buttons)
        if (isPopupVisible()) {
            renderSuggestionsPopup(guiGraphics, mouseX, mouseY, flicker, contentAlpha);
        }
    }

    private void renderInlineGhostHint(GuiGraphics guiGraphics, float contentAlpha) {
        if (!this.suggestionsOpen || this.suggestions.isEmpty() || !this.commandBox.isFocused()) {
            return;
        }
        String current = this.commandBox.getValue();
        if (this.commandBox.getCursorPosition() != current.length()) {
            return;
        }
        String choice = this.suggestions.get(Mth.clamp(this.selectedSuggestion, 0, this.suggestions.size() - 1));
        int safeStart = Mth.clamp(this.suggestStart, 0, current.length());
        String typedToken = current.substring(safeStart);
        if (!choice.toLowerCase().startsWith(typedToken.toLowerCase()) || choice.length() <= typedToken.length()) {
            return;
        }
        String remainder = choice.substring(typedToken.length());
        int textWidth = this.font.width(current);
        int drawX = this.commandBox.getX() + textWidth;
        int maxRight = this.clearBtnLeft - 8;
        if (drawX >= maxRight) {
            return;
        }
        int avail = maxRight - drawX;
        String clipped = this.font.plainSubstrByWidth(remainder, avail);
        if (!clipped.isEmpty()) {
            guiGraphics.drawString(this.font, clipped, drawX, this.commandBox.getY(),
                    withAlpha(PHOSPHOR_MAIN, (int) (105 * contentAlpha)), false);
        }
    }

    private void renderSuggestionsPopup(GuiGraphics guiGraphics, int mouseX, int mouseY,
                                        float flicker, float contentAlpha) {
        int total = this.suggestions.size();
        int visible = Math.min(total, MAX_VISIBLE_SUGGESTIONS);
        int listAreaH = visible * SUGGESTION_ROW_HEIGHT + 3;
        int popupH = listAreaH + SUGGESTION_FOOTER_HEIGHT;
        this.popupBottom = this.popupTop + popupH;

        int l = this.popupLeft;
        int t = this.popupTop;
        int r = this.popupRight;
        int b = this.popupBottom;
        int footerTop = b - SUGGESTION_FOOTER_HEIGHT;

        // Solid dark CRT backing with subtle glow so buttons underneath never bleed through
        guiGraphics.fill(l - 1, t, r + 1, b + 1, withAlpha(0x010703, (int) (248 * contentAlpha)));
        guiGraphics.fill(l, t, r, b, withAlpha(0x021208, (int) (252 * contentAlpha)));
        drawRectOutline(guiGraphics, l, t, r, b, withAlpha(PHOSPHOR_MAIN, (int) (225 * contentAlpha * flicker)));

        boolean hasScrollbar = total > MAX_VISIBLE_SUGGESTIONS;
        int contentRight = hasScrollbar ? r - 7 : r - 3;

        // Compute current filter token from the EditBox for match highlighting
        String raw = this.commandBox.getValue();
        int safeStart = Mth.clamp(this.suggestStart, 0, raw.length());
        int safeCursor = Mth.clamp(this.commandBox.getCursorPosition(), safeStart, raw.length());
        String filter = raw.substring(safeStart, safeCursor).trim();

        for (int row = 0; row < visible; row++) {
            int idx = this.suggestionScroll + row;
            if (idx >= total) {
                break;
            }
            String text = this.suggestions.get(idx);
            String tip = idx < this.suggestionTooltips.size() ? this.suggestionTooltips.get(idx) : "";
            int ry = t + 2 + row * SUGGESTION_ROW_HEIGHT;

            boolean isSelected = idx == this.selectedSuggestion;
            boolean isHovered = mouseX >= l + 1 && mouseX <= contentRight
                    && mouseY >= ry && mouseY < ry + SUGGESTION_ROW_HEIGHT;

            if (isSelected) {
                guiGraphics.fill(l + 1, ry, contentRight, ry + SUGGESTION_ROW_HEIGHT,
                        withAlpha(PHOSPHOR_BRIGHT, (int) (235 * contentAlpha * flicker)));
            } else if (isHovered) {
                guiGraphics.fill(l + 1, ry, contentRight, ry + SUGGESTION_ROW_HEIGHT,
                        withAlpha(0x062C13, (int) (240 * contentAlpha)));
            }

            boolean isResLoc = isResourceLocation(text);
            int colonIdx = isResLoc ? text.indexOf(':') : -1;
            String namespace = isResLoc ? text.substring(0, colonIdx) : "";
            boolean isModded = isResLoc && !"minecraft".equals(namespace);

            // Reserve right-side space for optional tooltip OR subtle MOD badge
            int rightReserve = 0;
            String rightTag = "";
            boolean tagIsTooltip = false;
            if (!tip.isEmpty()) {
                rightTag = this.font.plainSubstrByWidth(tip, 96);
                rightReserve = this.font.width(rightTag) + 6;
                tagIsTooltip = true;
            } else if (isModded) {
                rightTag = "MOD";
                rightReserve = this.font.width(rightTag) + 8;
            }

            int textX = l + 5;
            int maxTextW = Math.max(40, (contentRight - rightReserve) - textX - 2);
            int textY = ry + 2;

            if (isResLoc) {
                String nsPrefix = namespace + ":";
                String itemPath = text.substring(colonIdx + 1);
                String nameFilter = filter.contains(":")
                        ? filter.substring(filter.indexOf(':') + 1)
                        : filter;

                int nsColor = isSelected
                        ? (isModded ? withAlpha(0x031107, (int) (210 * contentAlpha))
                                    : withAlpha(0x0B401D, (int) (200 * contentAlpha)))
                        : (isModded ? withAlpha(0x84FFAD, (int) (215 * contentAlpha))
                                    : withAlpha(PHOSPHOR_DIM, (int) (210 * contentAlpha)));

                int pathColor = isSelected
                        ? withAlpha(0x031107, (int) (255 * contentAlpha))
                        : withAlpha(isHovered ? 0x5BFF93 : PHOSPHOR_MAIN, (int) (245 * contentAlpha));
                int matchColor = isSelected
                        ? withAlpha(0x000000, (int) (255 * contentAlpha))
                        : withAlpha(0xC7FFD9, (int) (255 * contentAlpha));

                String clippedNs = this.font.plainSubstrByWidth(nsPrefix, maxTextW);
                guiGraphics.drawString(this.font, clippedNs, textX, textY, nsColor, false);
                int nsW = this.font.width(clippedNs);
                int remainW = maxTextW - nsW;
                if (remainW > 8) {
                    drawHighlightedSegment(guiGraphics, itemPath, nameFilter,
                            textX + nsW, textY, remainW, pathColor, matchColor, contentAlpha, isSelected);
                }
            } else {
                int mainColor = isSelected
                        ? withAlpha(0x031107, (int) (255 * contentAlpha))
                        : withAlpha(isHovered ? 0x5BFF93 : PHOSPHOR_MAIN, (int) (245 * contentAlpha));
                int matchColor = isSelected
                        ? withAlpha(0x000000, (int) (255 * contentAlpha))
                        : withAlpha(0xC7FFD9, (int) (255 * contentAlpha));
                drawHighlightedSegment(guiGraphics, text, filter,
                        textX, textY, maxTextW, mainColor, matchColor, contentAlpha, isSelected);
            }

            // Right-side tooltip or compact MOD badge
            if (!rightTag.isEmpty()) {
                int tagW = this.font.width(rightTag);
                int tagX = contentRight - tagW - 3;
                if (tagIsTooltip) {
                    int tipCol = isSelected
                            ? withAlpha(0x073617, (int) (235 * contentAlpha))
                            : withAlpha(PHOSPHOR_DIM, (int) (215 * contentAlpha));
                    guiGraphics.drawString(this.font, rightTag, tagX, textY, tipCol, false);
                } else {
                    int badgeCol = isSelected
                            ? withAlpha(0x031107, (int) (200 * contentAlpha))
                            : withAlpha(0x84FFAD, (int) (195 * contentAlpha));
                    drawRectOutline(guiGraphics, tagX - 2, ry + 1, tagX + tagW + 2, ry + SUGGESTION_ROW_HEIGHT - 1,
                            withAlpha(isSelected ? 0x031107 : 0x84FFAD, (int) (125 * contentAlpha)));
                    guiGraphics.drawString(this.font, rightTag, tagX, textY, badgeCol, false);
                }
            }
        }

        // Slim 3px phosphor scrollbar inside the list area
        if (hasScrollbar) {
            int trackL = r - 5;
            int trackR = r - 2;
            int trackT = t + 2;
            int trackB = footerTop - 2;
            int trackH = Math.max(4, trackB - trackT);
            guiGraphics.fill(trackL, trackT, trackR, trackB, withAlpha(PHOSPHOR_DARK, (int) (220 * contentAlpha)));

            int thumbH = Math.max(8, (int) (trackH * ((float) visible / total)));
            int maxScroll = total - visible;
            int thumbT = trackT + Math.round((trackH - thumbH) * ((float) this.suggestionScroll / maxScroll));
            guiGraphics.fill(trackL, thumbT, trackR, thumbT + thumbH,
                    withAlpha(PHOSPHOR_BRIGHT, (int) (225 * contentAlpha)));
        }

        // Minimalist footer micro-bar: "1–5 / 120"   "↑↓ • SCROLL • TAB"
        guiGraphics.fill(l + 1, footerTop, r - 1, b - 1, withAlpha(0x03190B, (int) (252 * contentAlpha)));
        guiGraphics.fill(l + 1, footerTop, r - 1, footerTop + 1, withAlpha(PHOSPHOR_MAIN, (int) (80 * contentAlpha)));

        int startShown = this.suggestionScroll + 1;
        int endShown = Math.min(total, this.suggestionScroll + visible);
        String counter = startShown + "\u2013" + endShown + " / " + total;
        guiGraphics.drawString(this.font, counter, l + 5, footerTop + 2,
                withAlpha(0x169A42, (int) (235 * contentAlpha)), false);

        String controls = "\u2191\u2193 \u2022 SCROLL \u2022 TAB";
        guiGraphics.drawString(this.font, controls, r - 5 - this.font.width(controls), footerTop + 2,
                withAlpha(PHOSPHOR_DIM, (int) (225 * contentAlpha)), false);
    }

    private void drawHighlightedSegment(GuiGraphics guiGraphics, String text, String query,
                                        int x, int y, int maxW, int normalColor, int matchColor,
                                        float contentAlpha, boolean isSelected) {
        String clipped = this.font.plainSubstrByWidth(text, maxW);
        if (clipped.isEmpty()) {
            return;
        }
        if (query == null || query.isEmpty()) {
            guiGraphics.drawString(this.font, clipped, x, y, normalColor, false);
            return;
        }
        int idx = clipped.toLowerCase().indexOf(query.toLowerCase());
        if (idx < 0) {
            guiGraphics.drawString(this.font, clipped, x, y, normalColor, false);
            return;
        }
        int endIdx = Math.min(clipped.length(), idx + query.length());
        String before = clipped.substring(0, idx);
        String match = clipped.substring(idx, endIdx);
        String after = clipped.substring(endIdx);

        int drawX = x;
        if (!before.isEmpty()) {
            guiGraphics.drawString(this.font, before, drawX, y, normalColor, false);
            drawX += this.font.width(before);
        }
        int matchW = this.font.width(match);
        guiGraphics.drawString(this.font, match, drawX, y, matchColor, false);
        // Subtle 1px underline right beneath matched characters
        int lineColor = isSelected
                ? withAlpha(0x000000, (int) (210 * contentAlpha))
                : withAlpha(0xC7FFD9, (int) (200 * contentAlpha));
        guiGraphics.fill(drawX, y + 8, drawX + matchW, y + 9, lineColor);
        drawX += matchW;
        if (!after.isEmpty()) {
            guiGraphics.drawString(this.font, after, drawX, y, normalColor, false);
        }
    }

    private static boolean isResourceLocation(String text) {
        int colon = text.indexOf(':');
        if (colon <= 0 || colon >= text.length() - 1 || text.indexOf(' ') >= 0) {
            return false;
        }
        for (int i = 0; i < colon; i++) {
            char c = text.charAt(i);
            boolean valid = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '.';
            if (!valid) {
                return false;
            }
        }
        return true;
    }

    private void renderCommandConsole(GuiGraphics guiGraphics, int mouseX, int mouseY,
                                      long now, float elapsed, float flicker, float contentAlpha) {
        int l = this.inputBoxLeft;
        int t = this.inputBoxTop;
        int r = this.inputBoxRight;
        int b = this.inputBoxBottom;

        String raw = this.commandBox.getValue();
        String trimmed = raw.trim();
        boolean focused = this.commandBox.isFocused();
        boolean hasText = !trimmed.isEmpty();

        float typePulse = Mth.clamp(1.0F - ((now - this.lastTypeTimeMs) / 180.0F), 0.0F, 1.0F);
        float focusGlow = focused ? (0.78F + 0.22F * Mth.sin(elapsed * 4.5F)) : 0.35F;

        // 1. Top attached micro-header bar: [ CMD://INPUT ] [LIST]  ....  ● READY
        int headerY = t - 11;
        String tabText = " CMD://INPUT ";
        int tabW = this.font.width(tabText);
        guiGraphics.fill(l, headerY, l + tabW, t,
                withAlpha(focused ? PHOSPHOR_DARK : 0x03160A, (int) (235 * contentAlpha)));
        guiGraphics.fill(l, headerY, l + tabW, headerY + 1,
                withAlpha(focused ? PHOSPHOR_BRIGHT : PHOSPHOR_DIM, (int) (230 * contentAlpha)));
        guiGraphics.fill(l, headerY, l + 1, t,
                withAlpha(focused ? PHOSPHOR_BRIGHT : PHOSPHOR_DIM, (int) (230 * contentAlpha)));
        guiGraphics.fill(l + tabW - 1, headerY, l + tabW, t,
                withAlpha(focused ? PHOSPHOR_BRIGHT : PHOSPHOR_DIM, (int) (230 * contentAlpha)));
        guiGraphics.drawString(this.font, tabText, l + 1, headerY + 2,
                withAlpha(focused ? PHOSPHOR_BRIGHT : PHOSPHOR_MAIN, (int) (245 * contentAlpha * flicker)), false);

        // Clickable [LIST] button next to CMD://INPUT tab
        boolean hoverList = mouseX >= this.listBtnLeft && mouseX <= this.listBtnRight
                && mouseY >= this.listBtnTop && mouseY <= this.listBtnBottom;
        if (this.suggestionsOpen || hoverList) {
            guiGraphics.fill(this.listBtnLeft, headerY + 1, this.listBtnRight, t - 1,
                    withAlpha(PHOSPHOR_BRIGHT, (int) ((hoverList ? 235 : 175) * contentAlpha)));
            guiGraphics.drawString(this.font, "[LIST]", this.listBtnLeft + 2, headerY + 2,
                    withAlpha(0x031107, (int) (255 * contentAlpha)), false);
        } else {
            guiGraphics.fill(this.listBtnLeft, headerY + 1, this.listBtnRight, t - 1,
                    withAlpha(PHOSPHOR_DARK, (int) (200 * contentAlpha)));
            guiGraphics.drawString(this.font, "[LIST]", this.listBtnLeft + 2, headerY + 2,
                    withAlpha(PHOSPHOR_MAIN, (int) (220 * contentAlpha)), false);
        }

        // Right status badge
        String statusText;
        int statusColor;
        if (this.closeMode == CLOSE_EXECUTE) {
            statusText = "TRANSMITTING";
            statusColor = PHOSPHOR_BRIGHT;
        } else if (hasText) {
            statusText = "READY";
            statusColor = PHOSPHOR_BRIGHT;
        } else {
            statusText = "STANDBY";
            statusColor = PHOSPHOR_DIM;
        }
        int statusW = this.font.width(statusText);
        int dotX = r - statusW - 8;
        int dotColor = withAlpha(statusColor,
                (int) ((hasText ? (170 + 85 * Math.abs(Mth.sin(elapsed * 5.0F))) : 210) * contentAlpha));
        guiGraphics.fill(dotX, headerY + 3, dotX + 4, headerY + 7, dotColor);
        guiGraphics.drawString(this.font, statusText, r - statusW, headerY + 2,
                withAlpha(statusColor, (int) (235 * contentAlpha * flicker)), false);

        // 2. Soft outer phosphor aura when focused or typing
        if (focused || typePulse > 0.01F) {
            int auraAlpha = (int) ((24 * focusGlow + 28 * typePulse) * contentAlpha * flicker);
            guiGraphics.fill(l - 3, t - 2, r + 3, b + 2, withAlpha(PHOSPHOR_MAIN, auraAlpha));
        }

        // 3. Recessed dark phosphor tray
        guiGraphics.fillGradient(l, t, r, b,
                withAlpha(0x03190B, (int) (238 * contentAlpha)),
                withAlpha(0x052811, (int) (218 * contentAlpha)));
        guiGraphics.fill(l + 1, t + 1, r - 1, t + 2, withAlpha(0x000000, (int) (130 * contentAlpha)));

        int baseBorder = withAlpha(PHOSPHOR_DIM, (int) ((focused ? 200 : 120) * contentAlpha));
        guiGraphics.fill(l, t, r, t + 1, baseBorder);
        guiGraphics.fill(l, b - 1, r, b, baseBorder);
        guiGraphics.fill(l, t, l + 1, b, baseBorder);
        guiGraphics.fill(r - 1, t, r, b, baseBorder);

        int bracketColor = withAlpha(PHOSPHOR_BRIGHT,
                (int) ((160 + 95 * Math.max(focusGlow * 0.6F, typePulse)) * contentAlpha * flicker));
        drawCornerBrackets(guiGraphics, l - 1, t - 1, r + 1, b + 1, 7, bracketColor);

        // 4. Signature Fallout 4 inverted '>_ ' prompt block on left edge
        int badgeR = l + 28;
        if (focused) {
            int badgeBgAlpha = (int) ((210 + 45 * typePulse) * contentAlpha * flicker);
            guiGraphics.fill(l + 1, t + 1, badgeR, b - 2, withAlpha(PHOSPHOR_BRIGHT, badgeBgAlpha));
            guiGraphics.drawString(this.font, ">_", l + 8, t + 10,
                    withAlpha(0x031107, (int) (255 * contentAlpha)), false);
        } else {
            guiGraphics.fill(l + 1, t + 1, badgeR, b - 2, withAlpha(PHOSPHOR_DARK, (int) (200 * contentAlpha)));
            guiGraphics.fill(badgeR, t + 1, badgeR + 1, b - 2, withAlpha(PHOSPHOR_DIM, (int) (190 * contentAlpha)));
            guiGraphics.drawString(this.font, ">_", l + 8, t + 10,
                    withAlpha(PHOSPHOR_MAIN, (int) (210 * contentAlpha)), false);
        }

        // 5. Dotted terminal baseline ruler directly beneath the EditBox text
        int ruleY = b - 6;
        int ruleStart = badgeR + 7;
        int ruleEnd = hasText ? this.clearBtnLeft - 7 : r - 8;
        int dotRuleColor = withAlpha(PHOSPHOR_MAIN, (int) ((focused ? 65 : 35) * contentAlpha));
        for (int dx = ruleStart; dx < ruleEnd; dx += 4) {
            guiGraphics.fill(dx, ruleY, dx + 2, ruleY + 1, dotRuleColor);
        }

        // 6. Optional inline '[X]' clear button when text is present
        if (hasText && this.closeMode == CLOSE_NONE) {
            boolean hoveredClear = mouseX >= this.clearBtnLeft && mouseX <= this.clearBtnRight
                    && mouseY >= this.clearBtnTop && mouseY <= this.clearBtnBottom;
            if (hoveredClear) {
                guiGraphics.fill(this.clearBtnLeft, this.clearBtnTop, this.clearBtnRight, this.clearBtnBottom,
                        withAlpha(PHOSPHOR_BRIGHT, (int) (235 * contentAlpha)));
                guiGraphics.drawCenteredString(this.font, "X",
                        (this.clearBtnLeft + this.clearBtnRight) / 2,
                        this.clearBtnTop + 4,
                        withAlpha(0x031107, (int) (255 * contentAlpha)));
            } else {
                guiGraphics.fill(this.clearBtnLeft, this.clearBtnTop, this.clearBtnRight, this.clearBtnBottom,
                        withAlpha(PHOSPHOR_DARK, (int) (175 * contentAlpha)));
                drawRectOutline(guiGraphics, this.clearBtnLeft, this.clearBtnTop, this.clearBtnRight, this.clearBtnBottom,
                        withAlpha(PHOSPHOR_DIM, (int) (210 * contentAlpha)));
                guiGraphics.drawCenteredString(this.font, "X",
                        (this.clearBtnLeft + this.clearBtnRight) / 2,
                        this.clearBtnTop + 4,
                        withAlpha(PHOSPHOR_MAIN, (int) (220 * contentAlpha)));
            }
        }

        // 7. Bottom animated buffer/energy scan bar along input floor
        int barL = l + 1;
        int barR = r - 1;
        int barW = barR - barL;
        int barY = b - 2;
        guiGraphics.fill(barL, barY, barR, barY + 1, withAlpha(PHOSPHOR_DARK, (int) (220 * contentAlpha)));

        float ratio = Mth.clamp(raw.length() / (float) ExecuteCommandPacket.MAX_COMMAND_LENGTH, 0.0F, 1.0F);
        int fillW = hasText ? Math.max(10, (int) (barW * Math.min(1.0F, ratio * 6.0F))) : 0;
        if (fillW > 0) {
            guiGraphics.fill(barL, barY, barL + fillW, barY + 1,
                    withAlpha(PHOSPHOR_BRIGHT, (int) (210 * contentAlpha * flicker)));
        }
        if (focused && this.closeMode == CLOSE_NONE) {
            float sweep = (elapsed * 0.85F) % 1.0F;
            int swW = 46;
            int sx = barL + (int) (sweep * (barW - swW));
            guiGraphics.fill(sx, barY, sx + swW, barY + 1,
                    withAlpha(0x88FFAA, (int) ((110 + 110 * typePulse) * contentAlpha)));
        }

        // 8. Live command telemetry readout below input console (hidden only while dropdown overlays it)
        if (!isPopupVisible()) {
            int infoY = b + 4;
            String telemetry;
            if (!hasText) {
                telemetry = "PRESS TAB OR CLICK [LIST] FOR COMMANDS";
            } else {
                String normalized = trimmed.startsWith("/") ? trimmed.substring(1).trim() : trimmed;
                String[] parts = normalized.split("\\s+");
                String rootCmd = parts.length > 0 ? truncate(parts[0].toUpperCase(), 14) : "";
                int args = Math.max(0, parts.length - 1);
                telemetry = "CMD:" + rootCmd + "  |  ARGS:" + args;
            }
            guiGraphics.drawString(this.font, telemetry, l + 1, infoY,
                    withAlpha(hasText ? PHOSPHOR_MAIN : PHOSPHOR_DIM, (int) (215 * contentAlpha)), false);

            String counter = raw.length() + "/" + ExecuteCommandPacket.MAX_COMMAND_LENGTH + " B";
            guiGraphics.drawString(this.font, counter, r - this.font.width(counter), infoY,
                    withAlpha(raw.length() > 900 ? 0xFF7A59 : PHOSPHOR_DIM, (int) (220 * contentAlpha)), false);
        }
    }

    private void drawCrtBezel(GuiGraphics guiGraphics, int l, int t, int r, int b,
                              int sl, int st, int sr, int sb, float elapsed, float alpha) {
        int a = (int) (255 * alpha);

        guiGraphics.fill(l + 6, t + 8, r + 6, b + 8, withAlpha(0x000000, (int) (75 * alpha)));
        guiGraphics.fill(l + 3, t + 5, r + 4, b + 5, withAlpha(0x000000, (int) (135 * alpha)));

        guiGraphics.fill(l - 1, t - 1, r + 1, b + 1, withAlpha(0x0C0F0D, a));
        guiGraphics.fillGradient(l, t, r, b, withAlpha(0x3D463F, a), withAlpha(0x1E231F, a));

        for (int y = t + 3; y < b - 3; y += 3) {
            int hash = (y * 37) & 15;
            if (hash < 4) {
                guiGraphics.fill(l + 2, y, r - 2, y + 1, withAlpha(0x5A665C, (int) ((10 + hash * 4) * alpha)));
            } else if (hash > 12) {
                guiGraphics.fill(l + 2, y, r - 2, y + 1, withAlpha(0x0F1310, (int) ((14 + (hash - 12) * 5) * alpha)));
            }
        }

        guiGraphics.fill(l, t, r, t + 2, withAlpha(0x5B665D, a));
        guiGraphics.fill(l + 1, t + 2, r - 1, t + 3, withAlpha(0x4A544C, (int) (210 * alpha)));
        guiGraphics.fill(l, t, l + 2, b, withAlpha(0x4E5850, a));
        guiGraphics.fill(l + 2, t + 2, l + 3, b - 2, withAlpha(0x3B443D, (int) (185 * alpha)));
        guiGraphics.fill(l, b - 2, r, b, withAlpha(0x101411, a));
        guiGraphics.fill(r - 2, t, r, b, withAlpha(0x101411, a));
        guiGraphics.fill(r - 3, t + 2, r - 2, b - 2, withAlpha(0x181E19, (int) (210 * alpha)));

        int ml = sl - 9;
        int mt = st - 8;
        int mr = sr + 9;
        int mb = sb + 8;
        guiGraphics.fill(ml, mt, mr, mb, withAlpha(0x232924, (int) (245 * alpha)));
        guiGraphics.fill(ml, mt, mr, mt + 2, withAlpha(0x111512, a));
        guiGraphics.fill(ml, mt, ml + 2, mb, withAlpha(0x151A16, a));
        guiGraphics.fill(ml, mb - 2, mr, mb, withAlpha(0x3F4840, (int) (220 * alpha)));
        guiGraphics.fill(mr - 2, mt, mr, mb, withAlpha(0x343C35, (int) (200 * alpha)));

        int seamY = sb + 11;
        guiGraphics.fill(l + 5, seamY, r - 5, seamY + 1, withAlpha(0x0E120F, (int) (215 * alpha)));
        guiGraphics.fill(l + 5, seamY + 1, r - 5, seamY + 2, withAlpha(0x465048, (int) (115 * alpha)));

        drawGrimeAndRust(guiGraphics, l, t, r, b, ml, mt, mr, mb, seamY, alpha);
        drawDustPatches(guiGraphics, l, t, r, b, sl, st, sr, sb, alpha);
        drawChipsAndScratches(guiGraphics, l, t, r, b, ml, mt, mr, mb, seamY, alpha);

        drawWeatheredScrew(guiGraphics, l + 8, t + 8, alpha, true);
        drawWeatheredScrew(guiGraphics, r - 13, t + 8, alpha, false);
        drawWeatheredScrew(guiGraphics, l + 8, b - 13, alpha, true);
        drawWeatheredScrew(guiGraphics, r - 13, b - 13, alpha, false);

        int chinTop = sb + 14;
        int chinCenterY = chinTop + 10;

        int plateL = l + 24;
        int plateT = chinCenterY - 7;
        int plateR = plateL + 50;
        int plateB = chinCenterY + 7;
        guiGraphics.fill(plateL - 1, plateT - 1, plateR + 1, plateB + 1, withAlpha(0x0E110E, a));
        guiGraphics.fillGradient(plateL, plateT, plateR, plateB, withAlpha(0x6D736B, a), withAlpha(0x454A44, a));
        guiGraphics.fill(plateL, plateT, plateR, plateT + 1, withAlpha(0x8E958C, (int) (180 * alpha)));
        guiGraphics.fill(plateL + 14, plateT + 1, plateL + 22, plateT + 4, withAlpha(0x3E2A1A, (int) (65 * alpha)));
        guiGraphics.fill(plateR - 12, plateB - 4, plateR - 2, plateB - 1, withAlpha(0x2B1F14, (int) (80 * alpha)));
        guiGraphics.fill(plateL + 2, plateT + 2, plateL + 4, plateT + 4, withAlpha(0x252A25, a));
        guiGraphics.fill(plateR - 4, plateT + 2, plateR - 2, plateT + 4, withAlpha(0x252A25, a));
        guiGraphics.fill(plateL + 2, plateB - 4, plateL + 4, plateB - 2, withAlpha(0x252A25, a));
        guiGraphics.fill(plateR - 4, plateB - 4, plateR - 2, plateB - 2, withAlpha(0x252A25, a));
        guiGraphics.drawString(this.font, "ROBCO", plateL + 10, plateT + 3, withAlpha(0x161916, (int) (235 * alpha)), false);

        int ventStartX = plateR + 16;
        for (int i = 0; i < 12; i++) {
            int vx = ventStartX + i * 7;
            guiGraphics.fill(vx, chinCenterY - 5, vx + 4, chinCenterY + 5, withAlpha(0x0B0E0C, a));
            guiGraphics.fill(vx, chinCenterY + 4, vx + 4, chinCenterY + 5, withAlpha(0x5B574B, (int) (125 * alpha)));
            if (i == 2 || i == 3 || i == 7 || i == 10) {
                guiGraphics.fill(vx + 1, chinCenterY + 6, vx + 3, chinCenterY + 9 + (i % 3),
                        withAlpha(0x3A2416, (int) (75 * alpha)));
            }
        }

        drawRotaryDial(guiGraphics, r - 112, chinCenterY, 0.35F, alpha);
        drawRotaryDial(guiGraphics, r - 84, chinCenterY, 0.72F, alpha);

        int swL = r - 58;
        int swT = chinCenterY - 5;
        guiGraphics.fill(swL - 1, swT - 1, swL + 11, swT + 11, withAlpha(0x0C0F0D, a));
        guiGraphics.fillGradient(swL, swT, swL + 10, swT + 10, withAlpha(0x3D251C, a), withAlpha(0x1E120E, a));
        guiGraphics.fill(swL + 1, swT + 1, swL + 9, swT + 4, withAlpha(0x6E3B28, (int) (200 * alpha)));
        guiGraphics.fill(swL + 3, swT + 6, swL + 7, swT + 7, withAlpha(0x889189, (int) (150 * alpha)));

        float ledPulse = 0.70F + 0.30F * Mth.sin(elapsed * 4.2F);
        int ledCx = r - 32;
        int ledCy = chinCenterY;
        guiGraphics.fill(ledCx - 8, ledCy - 7, ledCx + 8, ledCy + 7,
                withAlpha(PHOSPHOR_BRIGHT, (int) (24 * ledPulse * alpha)));
        guiGraphics.fill(ledCx - 4, ledCy - 4, ledCx + 4, ledCy + 4, withAlpha(0x121613, a));
        guiGraphics.fill(ledCx - 3, ledCy - 3, ledCx + 3, ledCy + 3, withAlpha(0x68726A, a));
        guiGraphics.fill(ledCx - 2, ledCy - 2, ledCx + 2, ledCy + 2,
                withAlpha(PHOSPHOR_MAIN, (int) (235 * ledPulse * alpha)));
        guiGraphics.fill(ledCx - 1, ledCy - 1, ledCx + 1, ledCy + 1,
                withAlpha(0xB8FFCE, (int) (255 * ledPulse * alpha)));
    }

    private static void drawGrimeAndRust(GuiGraphics guiGraphics, int l, int t, int r, int b,
                                         int ml, int mt, int mr, int mb, int seamY, float alpha) {
        int grimeDark = 0x1D1610;
        guiGraphics.fill(l + 2, t + 2, l + 28, t + 14, withAlpha(grimeDark, (int) (58 * alpha)));
        guiGraphics.fill(r - 32, t + 2, r - 2, t + 16, withAlpha(grimeDark, (int) (65 * alpha)));
        guiGraphics.fill(l + 2, b - 18, l + 34, b - 2, withAlpha(grimeDark, (int) (72 * alpha)));
        guiGraphics.fill(r - 30, b - 18, r - 2, b - 2, withAlpha(grimeDark, (int) (60 * alpha)));

        guiGraphics.fill(ml, mt, ml + 18, mt + 6, withAlpha(grimeDark, (int) (85 * alpha)));
        guiGraphics.fill(mr - 22, mt, mr, mt + 6, withAlpha(grimeDark, (int) (80 * alpha)));
        guiGraphics.fill(ml, mb - 5, ml + 26, mb, withAlpha(grimeDark, (int) (78 * alpha)));
        guiGraphics.fill(mr - 24, mb - 5, mr, mb, withAlpha(grimeDark, (int) (75 * alpha)));

        int rustDeep = 0x5A2C17;
        int rustMid = 0x7A4121;
        guiGraphics.fill(l + 6, t + 13, l + 13, t + 17, withAlpha(rustDeep, (int) (120 * alpha)));
        guiGraphics.fill(l + 9, t + 17, l + 11, t + 30, withAlpha(rustMid, (int) (72 * alpha)));
        guiGraphics.fill(l + 10, t + 30, l + 11, t + 39, withAlpha(rustDeep, (int) (48 * alpha)));

        guiGraphics.fill(r - 9, t + 78, r - 3, t + 92, withAlpha(rustDeep, (int) (95 * alpha)));
        guiGraphics.fill(r - 7, t + 82, r - 4, t + 99, withAlpha(rustMid, (int) (65 * alpha)));

        guiGraphics.fill(l + 14, seamY - 2, l + 34, seamY + 5, withAlpha(rustDeep, (int) (85 * alpha)));
        guiGraphics.fill(l + 18, seamY + 5, l + 22, seamY + 12, withAlpha(rustMid, (int) (55 * alpha)));

        guiGraphics.fill(r - 16, b - 16, r - 8, b - 8, withAlpha(rustDeep, (int) (90 * alpha)));
        guiGraphics.fill(r - 13, b - 8, r - 11, b - 3, withAlpha(rustMid, (int) (65 * alpha)));
    }

    private static void drawDustPatches(GuiGraphics guiGraphics, int l, int t, int r, int b,
                                        int sl, int st, int sr, int sb, float alpha) {
        int dustLight = 0x9C9582;
        int dustMid = 0x7A7465;

        guiGraphics.fill(l + 22, t + 2, r - 38, t + 4, withAlpha(dustMid, (int) (48 * alpha)));
        guiGraphics.fill(l + 44, t + 4, l + 120, t + 6, withAlpha(dustLight, (int) (30 * alpha)));
        guiGraphics.fill(r - 140, t + 3, r - 56, t + 5, withAlpha(dustLight, (int) (32 * alpha)));

        guiGraphics.fill(sl + 6, sb + 2, sl + 84, sb + 5, withAlpha(dustLight, (int) (42 * alpha)));
        guiGraphics.fill(sr - 102, sb + 2, sr - 14, sb + 5, withAlpha(dustMid, (int) (45 * alpha)));

        int[][] specks = {
                {18, 4}, {36, 6}, {58, 3}, {92, 7}, {146, 5}, {210, 4}, {268, 6}, {322, 4}, {356, 7},
                {8, 44}, {11, 78}, {6, 128}, {13, 172}, {16, 208},
                {408, 36}, {412, 62}, {409, 114}, {413, 158}, {407, 198},
                {42, 238}, {96, 241}, {154, 239}, {218, 242}, {274, 240}, {336, 241}, {388, 238}
        };
        for (int i = 0; i < specks.length; i++) {
            int px = l + specks[i][0];
            int py = t + specks[i][1];
            int size = (i % 3 == 0) ? 2 : 1;
            int col = (i % 2 == 0) ? dustLight : dustMid;
            guiGraphics.fill(px, py, px + size, py + size, withAlpha(col, (int) (68 * alpha)));
        }
    }

    private static void drawChipsAndScratches(GuiGraphics guiGraphics, int l, int t, int r, int b,
                                              int ml, int mt, int mr, int mb, int seamY, float alpha) {
        int a = (int) (255 * alpha);

        guiGraphics.fill(r - 7, t, r, t + 6, withAlpha(0x0A0D0B, a));
        guiGraphics.fill(r - 6, t + 1, r - 2, t + 5, withAlpha(0x1B1F1C, a));
        guiGraphics.fill(r - 8, t + 2, r - 5, t + 4, withAlpha(0x768077, (int) (205 * alpha)));
        guiGraphics.fill(r - 4, t + 5, r - 1, t + 7, withAlpha(0x5E675F, (int) (175 * alpha)));

        guiGraphics.fill(l + 42, b - 4, l + 56, b, withAlpha(0x131614, a));
        guiGraphics.fill(l + 44, b - 3, l + 53, b - 1, withAlpha(0x6E776F, (int) (190 * alpha)));

        guiGraphics.fill(ml + 58, mt, ml + 65, mt + 3, withAlpha(0x0E110E, a));
        guiGraphics.fill(ml + 59, mt + 1, ml + 63, mt + 2, withAlpha(0x7B857C, (int) (185 * alpha)));

        int[][] crack1 = {
                {r - 8, t + 6}, {r - 12, t + 9}, {r - 15, t + 13}, {r - 19, t + 16},
                {r - 22, t + 19}, {r - 24, t + 23}
        };
        drawCrackPath(guiGraphics, crack1, alpha);
        int[][] crack1Branch = {
                {r - 15, t + 13}, {r - 14, t + 17}, {r - 11, t + 20}
        };
        drawCrackPath(guiGraphics, crack1Branch, alpha);

        int[][] crack2 = {
                {l + 13, b - 12}, {l + 18, b - 15}, {l + 22, b - 17}, {l + 26, b - 21}
        };
        drawCrackPath(guiGraphics, crack2, alpha);

        drawScratch(guiGraphics, l + 3, t + 56, 8, 1, alpha);
        drawScratch(guiGraphics, l + 16, t + 140, 5, -1, alpha);
        drawScratch(guiGraphics, r - 18, t + 122, 10, 1, alpha);
        drawScratch(guiGraphics, l + 160, t + 3, 18, 0, alpha);
        drawScratch(guiGraphics, r - 134, seamY + 3, 14, 0, alpha);
        drawScratch(guiGraphics, l + 88, b - 6, 11, 0, alpha);
    }

    private static void drawCrackPath(GuiGraphics guiGraphics, int[][] pts, float alpha) {
        for (int i = 0; i < pts.length - 1; i++) {
            int x0 = pts[i][0];
            int y0 = pts[i][1];
            int x1 = pts[i + 1][0];
            int y1 = pts[i + 1][1];
            int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
            for (int s = 0; s <= steps; s++) {
                float t = steps == 0 ? 0.0F : (float) s / steps;
                int px = Math.round(Mth.lerp(t, x0, x1));
                int py = Math.round(Mth.lerp(t, y0, y1));
                guiGraphics.fill(px, py, px + 1, py + 1, withAlpha(0x070907, (int) (235 * alpha)));
                guiGraphics.fill(px + 1, py + 1, px + 2, py + 2, withAlpha(0x6D776E, (int) (95 * alpha)));
            }
        }
    }

    private static void drawScratch(GuiGraphics guiGraphics, int x, int y, int len, int slopeY, float alpha) {
        for (int i = 0; i < len; i++) {
            int px = x + i;
            int py = y + (slopeY == 0 ? 0 : (i * slopeY) / Math.max(1, len / 2));
            guiGraphics.fill(px, py, px + 1, py + 1, withAlpha(0x768077, (int) (130 * alpha)));
            guiGraphics.fill(px, py + 1, px + 1, py + 2, withAlpha(0x101411, (int) (150 * alpha)));
        }
    }

    private static void drawGlassEffects(GuiGraphics guiGraphics, int sl, int st, int sr, int sb,
                                         float bgAlpha, float contentAlpha) {
        int cornerCol = withAlpha(0x030604, (int) (255 * bgAlpha));

        int[] steps = {7, 4, 2, 1, 1};
        for (int row = 0; row < steps.length; row++) {
            int w = steps[row];
            guiGraphics.fill(sl, st + row, sl + w, st + row + 1, cornerCol);
            guiGraphics.fill(sr - w, st + row, sr, st + row + 1, cornerCol);
            guiGraphics.fill(sl, sb - 1 - row, sl + w, sb - row, cornerCol);
            guiGraphics.fill(sr - w, sb - 1 - row, sr, sb - row, cornerCol);
        }

        guiGraphics.fillGradient(sl, st, sr, st + 10,
                withAlpha(0x000000, (int) (85 * contentAlpha)), withAlpha(0x000000, 0));
        guiGraphics.fillGradient(sl, sb - 10, sr, sb,
                withAlpha(0x000000, 0), withAlpha(0x000000, (int) (95 * contentAlpha)));

        for (int i = 0; i < 34; i++) {
            int gx = sl + 10 + i * 2;
            int gy = st + 4 + i;
            if (gy < sb - 20) {
                guiGraphics.fill(gx, gy, gx + 14, gy + 1, withAlpha(0xD8FFE6, (int) (10 * contentAlpha)));
            }
        }
        for (int i = 0; i < 20; i++) {
            int gx = sl + 42 + i * 2;
            int gy = st + 4 + i;
            guiGraphics.fill(gx, gy, gx + 4, gy + 1, withAlpha(0xFFFFFF, (int) (14 * contentAlpha)));
        }

        int[][] glassCrack = {
                {sr - 2, sb - 18}, {sr - 7, sb - 13}, {sr - 12, sb - 11}, {sr - 18, sb - 5}
        };
        int[][] glassBranch = {
                {sr - 12, sb - 11}, {sr - 11, sb - 6}, {sr - 8, sb - 2}
        };
        drawGlassCrack(guiGraphics, glassCrack, contentAlpha);
        drawGlassCrack(guiGraphics, glassBranch, contentAlpha);

        int[][] motes = {
                {14, -6}, {28, -9}, {62, -5}, {122, -7}, {210, -4}, {296, -8}, {348, -14}, {358, -24}
        };
        for (int[] m : motes) {
            guiGraphics.fill(sl + m[0], sb + m[1], sl + m[0] + 1, sb + m[1] + 1,
                    withAlpha(0xB9CEBC, (int) (45 * contentAlpha)));
        }
    }

    private static void drawGlassCrack(GuiGraphics guiGraphics, int[][] pts, float alpha) {
        for (int i = 0; i < pts.length - 1; i++) {
            int x0 = pts[i][0];
            int y0 = pts[i][1];
            int x1 = pts[i + 1][0];
            int y1 = pts[i + 1][1];
            int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
            for (int s = 0; s <= steps; s++) {
                float t = steps == 0 ? 0.0F : (float) s / steps;
                int px = Math.round(Mth.lerp(t, x0, x1));
                int py = Math.round(Mth.lerp(t, y0, y1));
                guiGraphics.fill(px, py, px + 1, py + 1, withAlpha(0xB8FFCE, (int) (68 * alpha)));
                guiGraphics.fill(px, py + 1, px + 1, py + 2, withAlpha(0x020A05, (int) (135 * alpha)));
            }
        }
    }

    private static void drawWeatheredScrew(GuiGraphics guiGraphics, int x, int y, float alpha, boolean diagonal) {
        int a = (int) (255 * alpha);
        guiGraphics.fill(x - 1, y - 1, x + 6, y + 6, withAlpha(0x111512, (int) (200 * alpha)));
        guiGraphics.fillGradient(x, y, x + 5, y + 5, withAlpha(0x5B625C, a), withAlpha(0x282C28, a));
        guiGraphics.fill(x + 1, y + 3, x + 4, y + 4, withAlpha(0x5C331E, (int) (110 * alpha)));
        if (diagonal) {
            guiGraphics.fill(x + 1, y + 1, x + 2, y + 2, withAlpha(0x0C0F0D, a));
            guiGraphics.fill(x + 2, y + 2, x + 3, y + 3, withAlpha(0x0C0F0D, a));
            guiGraphics.fill(x + 3, y + 3, x + 4, y + 4, withAlpha(0x0C0F0D, a));
        } else {
            guiGraphics.fill(x + 1, y + 2, x + 4, y + 3, withAlpha(0x0C0F0D, a));
        }
    }

    private static void drawRotaryDial(GuiGraphics guiGraphics, int cx, int cy, float setting, float alpha) {
        int a = (int) (255 * alpha);
        guiGraphics.fill(cx - 7, cy - 6, cx + 7, cy + 7, withAlpha(0x0B0E0C, a));
        guiGraphics.fill(cx - 6, cy - 7, cx + 6, cy + 6, withAlpha(0x101411, a));
        guiGraphics.fillGradient(cx - 5, cy - 5, cx + 5, cy + 5, withAlpha(0x3F4640, a), withAlpha(0x1D211E, a));
        guiGraphics.fill(cx - 4, cy - 5, cx + 4, cy - 4, withAlpha(0x6C756D, (int) (190 * alpha)));
        float angle = Mth.lerp(setting, -2.3F, 2.3F) - (float) (Math.PI / 2.0);
        int tx = cx + Math.round(Mth.cos(angle) * 3.0F);
        int ty = cy + Math.round(Mth.sin(angle) * 3.0F);
        guiGraphics.fill(tx, ty, tx + 1, ty + 1, withAlpha(0xC9C2AC, (int) (225 * alpha)));
    }

    private static void drawCornerBrackets(GuiGraphics guiGraphics, int l, int t, int r, int b, int len, int color) {
        guiGraphics.fill(l, t, l + len, t + 1, color);
        guiGraphics.fill(l, t, l + 1, t + len, color);
        guiGraphics.fill(r - len, t, r, t + 1, color);
        guiGraphics.fill(r - 1, t, r, t + len, color);
        guiGraphics.fill(l, b - 1, l + len, b, color);
        guiGraphics.fill(l, b - len, l + 1, b, color);
        guiGraphics.fill(r - len, b - 1, r, b, color);
        guiGraphics.fill(r - 1, b - len, r, b, color);
    }

    private static void drawRectOutline(GuiGraphics guiGraphics, int l, int t, int r, int b, int color) {
        guiGraphics.fill(l, t, r, t + 1, color);
        guiGraphics.fill(l, b - 1, r, b, color);
        guiGraphics.fill(l, t, l + 1, b, color);
        guiGraphics.fill(r - 1, t, r, b, color);
    }

    private static String truncate(String s, int maxLen) {
        if (s.length() <= maxLen) return s;
        return s.substring(0, maxLen - 2) + "..";
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0F - t;
        return 1.0F - inv * inv * inv;
    }

    private static int withAlpha(int rgb, int alpha) {
        return (Mth.clamp(alpha, 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private class TerminalButton extends AbstractButton {
        private final Runnable onPressAction;
        private final boolean primary;
        private float hoverProgress = 0.0F;
        private float contentAlpha = 1.0F;
        private float flicker = 1.0F;
        private float delta = 0.016F;
        private float elapsed = 0.0F;

        public TerminalButton(int x, int y, int width, int height, Component message,
                              Runnable onPressAction, boolean primary) {
            super(x, y, width, height, message);
            this.onPressAction = onPressAction;
            this.primary = primary;
        }

        public void setState(float contentAlpha, float flicker, float delta, float elapsed) {
            this.contentAlpha = contentAlpha;
            this.flicker = flicker;
            this.delta = delta;
            this.elapsed = elapsed;
        }

        @Override
        public void onPress() {
            this.onPressAction.run();
        }

        @Override
        protected void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
            boolean hovered = this.active && this.isHoveredOrFocused();
            float target = hovered ? 1.0F : 0.0F;
            this.hoverProgress = Mth.lerp(Mth.clamp(this.delta * 14.0F, 0.0F, 1.0F), this.hoverProgress, target);

            int l = this.getX();
            int t = this.getY();
            int r = l + this.width;
            int b = t + this.height;

            if (!this.active) {
                guiGraphics.fill(l, t, r, b, withAlpha(PHOSPHOR_DARK, (int) (130 * this.contentAlpha)));
                drawRectOutline(guiGraphics, l, t, r, b, withAlpha(PHOSPHOR_DIM, (int) (120 * this.contentAlpha)));
                guiGraphics.drawCenteredString(
                        AdminTokenScreen.this.font,
                        this.getMessage(),
                        l + this.width / 2,
                        t + (this.height - 8) / 2,
                        withAlpha(PHOSPHOR_DIM, (int) (160 * this.contentAlpha))
                );
                return;
            }

            int bgFillAlpha = (int) (Mth.lerp(this.hoverProgress, this.primary ? 36 : 18, 235) * this.contentAlpha * this.flicker);
            int bgColor = this.primary ? PHOSPHOR_BRIGHT : PHOSPHOR_MAIN;

            if (this.hoverProgress > 0.05F) {
                guiGraphics.fill(l - 2, t - 2, r + 2, b + 2,
                        withAlpha(bgColor, (int) (this.hoverProgress * 55.0F * this.contentAlpha)));
            }

            guiGraphics.fill(l, t, r, b, withAlpha(bgColor, bgFillAlpha));
            drawRectOutline(guiGraphics, l, t, r, b,
                    withAlpha(this.primary ? PHOSPHOR_BRIGHT : PHOSPHOR_MAIN, (int) (230 * this.contentAlpha)));

            int txtColor = this.hoverProgress > 0.45F ? 0x031107 : (this.primary ? PHOSPHOR_BRIGHT : PHOSPHOR_MAIN);
            guiGraphics.drawCenteredString(
                    AdminTokenScreen.this.font,
                    this.getMessage(),
                    l + this.width / 2,
                    t + (this.height - 8) / 2,
                    withAlpha(txtColor, (int) (255 * this.contentAlpha * this.flicker))
            );
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narration) {
            this.defaultButtonNarrationText(narration);
        }
    }
}
