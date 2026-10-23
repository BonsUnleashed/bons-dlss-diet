package bons.dlssdiet.mixin;

import bons.dlssdiet.runtime.HandCapture;
import bons.dlssdiet.runtime.ItemCapture;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The first-person hand's transforms for its motion vectors (HandCapture): renderHandsWithItems (m_109314_) is called
 * by Oculus' HandRenderer with the hand projection set; Forge's patch hands each hand to
 * ForgeHooksClient.renderSpecificFirstPersonHand (other mods' first-person renderers start there) after the bobbing and
 * lag rotations; renderItem (m_269530_) gets the final pose of a held item. renderItem in any other display context is a
 * held item drawn in the world pass: it brackets ItemCapture (the pose itself comes from ItemRendererMixin). SRG names
 * (production), all optional: a mismatch only leaves the hand with camera-only motion.
 */
@Mixin(value = ItemInHandRenderer.class, remap = false)
public abstract class ItemInHandRendererMixin {
    @Inject(method = "m_109314_(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/player/LocalPlayer;I)V",
            at = @At("HEAD"), remap = false, require = 0)
    private void bons$handBegin(float partialTick, PoseStack poseStack, MultiBufferSource.BufferSource buffer,
                                LocalPlayer player, int light, CallbackInfo ci) {
        HandCapture.begin();
    }

    @Inject(method = "m_109314_(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/player/LocalPlayer;I)V",
            remap = false, require = 0, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraftforge/client/ForgeHooksClient;renderSpecificFirstPersonHand(Lnet/minecraft/world/InteractionHand;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IFFFFLnet/minecraft/world/item/ItemStack;)Z"))
    private void bons$handShared(float partialTick, PoseStack poseStack, MultiBufferSource.BufferSource buffer,
                                 LocalPlayer player, int light, CallbackInfo ci) {
        HandCapture.shared(poseStack.m_85850_().m_252922_());
    }

    @Inject(method = "m_269530_(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), remap = false, require = 0)
    private void bons$item(LivingEntity entity, ItemStack stack, ItemDisplayContext context, boolean leftHand,
                           PoseStack poseStack, MultiBufferSource buffer, int light, CallbackInfo ci) {
        if (context.m_269069_()) {
            if (entity == Minecraft.m_91087_().f_91074_) {
                HandCapture.pose(leftHand ? HandCapture.LEFT : HandCapture.RIGHT, poseStack.m_85850_().m_252922_());
            }
        } else if (entity != null) {
            // held in the world pass (mobs, other players, Better Combat's first-person player model): ItemCapture
            ItemCapture.begin(entity.m_19879_(), context.ordinal());
        }
    }

    @Inject(method = "m_269530_(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("RETURN"), remap = false, require = 0)
    private void bons$itemEnd(LivingEntity entity, ItemStack stack, ItemDisplayContext context, boolean leftHand,
                              PoseStack poseStack, MultiBufferSource buffer, int light, CallbackInfo ci) {
        ItemCapture.end();
    }
}
