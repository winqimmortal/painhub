package dev.ironminer;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.lwjgl.glfw.GLFW;

/**
 * Client-side iron-block tunnel helper for Minecraft 1.21.11 (Fabric).
 * It only starts block breaking when the raycast target is exactly Blocks.IRON_BLOCK.
 */
public final class IronMinerClient implements ClientModInitializer {
    // Approximate angles for a three-block-high wall: top, middle, bottom.
    // The lower target is angled farther down to include iron blocks at foot level.
    // Yaw is never changed, so the player can steer horizontally.
    private static final float[] PITCH_LEVELS = {-18.0F, 1.0F, 30.0F};

    private static final double REACH = 4.5D;
    private static final float PITCH_STEP_PER_TICK = 2.5F;
    private static final float PITCH_TOLERANCE = 0.8F;
    private static final int EMPTY_RAY_SKIP_TICKS = 36;
    private static final int NON_IRON_SKIP_TICKS = 5;

    private KeyBinding toggleKey;
    private boolean enabled;
    private int level;
    private int noTargetTicks;
    private BlockPos breakingPos;
    private Direction breakingSide = Direction.NORTH;

    @Override
    public void onInitializeClient() {
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.ironminer.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_H,
                KeyBinding.Category.MISC
        ));

        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
    }

    private void onClientTick(MinecraftClient client) {
        while (toggleKey.wasPressed()) {
            enabled = !enabled;
            if (enabled) {
                level = 0;
                noTargetTicks = 0;
                breakingPos = null;
                tell(client, "Iron Miner: ON — H чтобы остановить");
            } else {
                stopEverything(client);
                tell(client, "Iron Miner: OFF");
            }
        }

        if (!enabled) {
            return;
        }

        if (client.player == null || client.world == null || client.interactionManager == null) {
            enabled = false;
            stopEverything(client);
            return;
        }

        // Opening inventory/chat/menus or entering spectator mode stops the bot.
        if (client.currentScreen != null || !client.player.isAlive() || client.player.isSpectator()) {
            enabled = false;
            stopEverything(client);
            tell(client, "Iron Miner: остановлен");
            return;
        }

        // Walk forward using the player's yaw. Looking up/down does not change travel direction.
        client.options.forwardKey.setPressed(true);

        // A broken target means this layer is complete.
        if (breakingPos != null && !isIron(client, breakingPos)) {
            completeLayer(client);
            return;
        }

        // Smoothly position the camera for the current layer. Only pitch is modified.
        float targetPitch = PITCH_LEVELS[level];
        float currentPitch = client.player.getPitch();
        float pitchDelta = targetPitch - currentPitch;
        if (Math.abs(pitchDelta) > PITCH_TOLERANCE) {
            float step = Math.max(-PITCH_STEP_PER_TICK,
                    Math.min(PITCH_STEP_PER_TICK, pitchDelta));
            client.player.setPitch(currentPitch + step);
            stopBreaking(client);
            return;
        }

        HitResult hitResult = client.player.raycast(REACH, 1.0F, false);
        if (!(hitResult instanceof BlockHitResult blockHit)
                || hitResult.getType() != HitResult.Type.BLOCK) {
            stopBreaking(client);
            noTargetTicks++;
            if (noTargetTicks >= EMPTY_RAY_SKIP_TICKS) {
                completeLayer(client);
            }
            return;
        }

        BlockPos hitPos = blockHit.getBlockPos();
        if (!client.world.getBlockState(hitPos).isOf(Blocks.IRON_BLOCK)) {
            // Never mine stone, ores, deepslate, iron ore, or any other block.
            stopBreaking(client);
            noTargetTicks++;
            if (noTargetTicks >= NON_IRON_SKIP_TICKS) {
                completeLayer(client);
            }
            return;
        }

        noTargetTicks = 0;

        if (breakingPos != null && !breakingPos.equals(hitPos)) {
            stopBreaking(client);
        }

        if (breakingPos == null) {
            breakingPos = hitPos.toImmutable();
            breakingSide = blockHit.getSide();
            client.interactionManager.attackBlock(breakingPos, breakingSide);
        } else {
            client.interactionManager.updateBlockBreakingProgress(breakingPos, breakingSide);
        }
    }

    private boolean isIron(MinecraftClient client, BlockPos pos) {
        return client.world != null
                && client.world.getBlockState(pos).isOf(Blocks.IRON_BLOCK);
    }

    private void completeLayer(MinecraftClient client) {
        stopBreaking(client);
        noTargetTicks = 0;
        level = (level + 1) % PITCH_LEVELS.length;
    }

    private void stopBreaking(MinecraftClient client) {
        if (client.interactionManager != null && client.interactionManager.isBreakingBlock()) {
            client.interactionManager.cancelBlockBreaking();
        }
        breakingPos = null;
    }

    private void stopEverything(MinecraftClient client) {
        stopBreaking(client);
        if (client.options != null) {
            client.options.forwardKey.setPressed(false);
        }
        noTargetTicks = 0;
        level = 0;
    }

    private void tell(MinecraftClient client, String message) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal(message), true);
        }
    }
}
