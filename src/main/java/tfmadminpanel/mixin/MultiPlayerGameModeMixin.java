package tfmadminpanel.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tfmadminpanel.BanHammerHandler;

/**
 * Hooks player whack (attack), player interact, and item drops for TF Ban Hammer / Whack-to-Command.
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void tfm$onAttack(Player player, Entity target, CallbackInfo ci) {
        if (BanHammerHandler.onAttackPlayer(player, target)) {
            ci.cancel();
        }
    }

    @Inject(method = "interact", at = @At("HEAD"), cancellable = true)
    private void tfm$onInteract(Player player, Entity target, EntityHitResult hitResult, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (BanHammerHandler.onInteractPlayer(player, target, hand)) {
            cir.setReturnValue(InteractionResult.SUCCESS);
        }
    }

    @Inject(method = "dropItem", at = @At("HEAD"))
    private void tfm$onDropItem(LocalPlayer player, boolean fullStack, CallbackInfo ci) {
        BanHammerHandler.onDropHeldItem((MultiPlayerGameMode) (Object) this, player);
    }

    @Inject(method = "handleCreativeModeItemDrop", at = @At("HEAD"))
    private void tfm$onCreativeDrop(ItemStack stack, CallbackInfo ci) {
        BanHammerHandler.onCreativeDrop(stack);
    }

    @Inject(method = "handleContainerInput", at = @At("HEAD"))
    private void tfm$onContainerInput(int containerId, int slotNum, int buttonNum, ContainerInput input, Player player, CallbackInfo ci) {
        BanHammerHandler.onContainerInput((MultiPlayerGameMode) (Object) this, containerId, slotNum, input, player);
    }
}
