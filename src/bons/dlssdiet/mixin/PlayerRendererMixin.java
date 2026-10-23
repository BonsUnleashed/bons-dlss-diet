package bons.dlssdiet.mixin;

import bons.dlssdiet.runtime.HandCapture;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The bare first-person arms' poses for their motion vectors (HandCapture): ItemInHandRenderer.renderPlayerArm (and the
 * map hands) end in PlayerRenderer.renderRightHand (m_117770_) / renderLeftHand (m_117813_) with the arm's final pose.
 * SRG names (production), optional.
 */
@Mixin(value = PlayerRenderer.class, remap = false)
public abstract class PlayerRendererMixin {
    @Inject(method = "m_117770_(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;)V",
            at = @At("HEAD"), remap = false, require = 0)
    private void bons$rightArm(PoseStack poseStack, MultiBufferSource buffer, int light, AbstractClientPlayer player,
                               CallbackInfo ci) {
        HandCapture.pose(HandCapture.RIGHT, poseStack.m_85850_().m_252922_());
    }

    @Inject(method = "m_117813_(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;)V",
            at = @At("HEAD"), remap = false, require = 0)
    private void bons$leftArm(PoseStack poseStack, MultiBufferSource buffer, int light, AbstractClientPlayer player,
                              CallbackInfo ci) {
        HandCapture.pose(HandCapture.LEFT, poseStack.m_85850_().m_252922_());
    }
}
