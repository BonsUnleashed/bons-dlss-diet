package bons.dlssdiet.mixin;

import bons.dlssdiet.runtime.ItemCapture;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A held item's final pose for its motion vectors (ItemCapture): ItemRenderer.render (m_115143_) right after the display
 * transform (ForgeHooksClient.handleCameraTransforms, which also hands back the model actually drawn) and the
 * translate(-0.5) into the model's unit cube (PoseStack.translate(FFF) m_252880_, the first in the method). Taken here,
 * not in renderModelLists, because Embeddium cancels renderModelLists at its head for its own item path. SRG names
 * (production), optional: a mismatch only leaves held items with their holder's motion.
 */
@Mixin(value = ItemRenderer.class, remap = false)
public abstract class ItemRendererMixin {
    @Inject(method = "m_115143_(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/client/resources/model/BakedModel;)V",
            remap = false, require = 0, at = @At(value = "INVOKE", remap = false, ordinal = 0, shift = At.Shift.AFTER,
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;m_252880_(FFF)V"))
    private void bons$itemPose(ItemStack stack, ItemDisplayContext context, boolean leftHand, PoseStack poseStack,
                               MultiBufferSource buffer, int light, int overlay, BakedModel model, CallbackInfo ci) {
        ItemCapture.model(poseStack.m_85850_().m_252922_(), model, context.ordinal());
    }
}
