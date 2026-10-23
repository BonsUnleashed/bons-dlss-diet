package bons.dlssdiet.mixin;

import bons.dlssdiet.runtime.ItemCapture;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The world pass for held items' motion vectors (ItemCapture): LevelRenderer.renderLevel (m_109599_) brackets the entity
 * loop, where mobs' and players' held items (and Better Combat's first-person player model, which PlayerAnimator draws
 * there) are drawn; the inventory's player preview and HUD paper dolls come after it. (Oculus' ENTITIES phase cannot
 * serve: it is set by a render-state shard when the buffered entity vertices are drawn, not while entities are built.)
 * SRG name (production), optional: a mismatch only leaves held items with their holder's motion.
 */
@Mixin(value = LevelRenderer.class, remap = false)
public abstract class LevelRendererMixin {
    @Inject(method = "m_109599_(Lcom/mojang/blaze3d/vertex/PoseStack;FJZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;)V",
            at = @At("HEAD"), remap = false, require = 0)
    private void bons$levelBegin(PoseStack poseStack, float partialTick, long finishNanos, boolean renderBlockOutline,
                                 Camera camera, GameRenderer gameRenderer, LightTexture lightTexture, Matrix4f projection,
                                 CallbackInfo ci) {
        ItemCapture.levelBegin();
    }

    @Inject(method = "m_109599_(Lcom/mojang/blaze3d/vertex/PoseStack;FJZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;)V",
            at = @At("RETURN"), remap = false, require = 0)
    private void bons$levelEnd(PoseStack poseStack, float partialTick, long finishNanos, boolean renderBlockOutline,
                               Camera camera, GameRenderer gameRenderer, LightTexture lightTexture, Matrix4f projection,
                               CallbackInfo ci) {
        ItemCapture.levelEnd();
    }
}
