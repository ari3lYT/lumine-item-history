package ru.lumine.gearhistory.mixin;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets = {
    "net.minecraft.world.entity.LivingEntity",
    "net.minecraft.world.entity.player.Inventory",
    "net.minecraft.world.inventory.AbstractContainerMenu",
    "net.minecraft.world.inventory.EnchantmentMenu",
    "net.minecraft.world.level.block.entity.vault.VaultBlockEntity$Server",
    "net.minecraft.world.level.block.CrafterBlock",
    "net.minecraft.world.item.ProjectileWeaponItem",
    "net.minecraft.world.item.TridentItem"
})
abstract class HistoryTargets {}

@Mixin(targets = "net.minecraft.world.RandomizableContainer")
interface HistoryLootTarget {}
