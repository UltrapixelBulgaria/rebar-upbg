package io.github.pylonmc.rebar.nms.recipe.util

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.nms.recipe.util.StackedItemContentsWrapper.rawGetter
import io.papermc.paper.inventory.recipe.ItemOrExact
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.StackedContents
import net.minecraft.world.entity.player.StackedItemContents
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.Ingredient
import net.minecraft.world.item.crafting.Recipe
import org.bukkit.craftbukkit.inventory.CraftItemStack
import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import java.util.function.Predicate
import kotlin.math.min

object StackedItemContentsWrapper {
    var initialized = false
    lateinit var rawGetter: MethodHandle

    fun initialize() {
        if (initialized) return
        val lookup = MethodHandles.privateLookupIn(StackedItemContents::class.java, MethodHandles.lookup())
        rawGetter = lookup.findGetter(StackedItemContents::class.java, "raw", StackedContents::class.java)

        initialized = true
    }
}

@Suppress("UNCHECKED_CAST")
fun StackedItemContents.getRaw(): StackedContents<ItemOrExact> = rawGetter.invokeExact(this) as StackedContents<ItemOrExact>

/**
 *
 * Behaves like the StackedItemContents#accountStack, however for Rebar items we instead
 * account them as ItemOrExact#Exact when added to the StackedContents that handles crafting,
 * so that only exact picks, and not material pick, will show up as valid
 *
 * @param stack stack to add
 * @param maxStackSize max stack size of the itemstack, by default obtained with DataComponents#MAX_STACK_SIZE
 */
fun StackedItemContents.accountStackRebar(stack: ItemStack, maxStackSize: Int = stack.maxStackSize) {
    if (stack.isEmpty) return

    // Determine if this is a Rebar item
    if (RebarItem.isRebarItem(CraftItemStack.asBukkitMirror(stack))) {
        val min = min(maxStackSize, stack.count)
        val r = ItemOrExact.Exact(stack.copy())
        this.getRaw().account(r, min)
        return
    }

    this.accountSimpleStack(stack)
}

/**
 * Runs [block] while the plain material ingredients of [recipe] refuse Rebar items.
 *
 * Rebar items are accounted as [ItemOrExact.Exact], and Paper lets a plain ingredient accept an Exact whose material
 * fits. Without this, an ingredient of an iron block would take any machine whose base item is an iron block.
 * Ingredients that ask for an exact item or have their own predicate are left alone.
 */
fun <T> withoutRebarMaterialMatches(recipe: Recipe<*>, block: () -> T): T {
    val plain = recipe.placementInfo().ingredients().filter { it.stackPredicate == null && !it.isExact }.distinct()
    for (ingredient in plain) {
        ingredient.stackPredicate = Predicate { stack ->
            stack.`is`(ingredient.values)
                    && Inventory.isUsableForCrafting(stack)
                    && !RebarItem.isRebarItem(CraftItemStack.asBukkitMirror(stack))
        }
    }
    try {
        return block()
    } finally {
        // the ingredients belong to the server's recipe, so they must never keep our predicate
        for (ingredient in plain) {
            ingredient.stackPredicate = null
        }
    }
}

val NO_PREDICATE: Predicate<ItemStack> = Predicate { _ -> false }

fun StackedItemContents.canCraftRebar(recipe: Recipe<*>, output: StackedContents.Output<ItemOrExact>?) : Boolean {
    val info = recipe.placementInfo()
    if (info.isImpossibleToPlace) return false

    // stupid paper exact whatever is going on kaboom
    val ingredients = info.ingredients()
    for (ing in ingredients) {
        if (ing.stackPredicate == null && !ing.isExact) {
            ing.stackPredicate = NO_PREDICATE
        }
    }

    val canCraft = this.canCraft(ingredients, output)

    for (ing in ingredients) {
        if (ing.stackPredicate == NO_PREDICATE) {
            ing.stackPredicate = null
        }
    }
    return canCraft
}


fun StackedItemContents.getBiggestCraftableStackRebar(recipe: Recipe<*>, maxSize: Int, output: StackedContents.Output<ItemOrExact>?) : Int {
    val info = recipe.placementInfo()

    // stupid paper exact whatever is going on kaboom
    val ingredients = info.ingredients()
    for (ing in ingredients) {
        if (ing.stackPredicate == null && !ing.isExact) {
            ing.stackPredicate = NO_PREDICATE
        }
    }

    val canCraft = this.getRaw().tryPickAll(ingredients, maxSize, output);

    for (ing in ingredients) {
        if (ing.stackPredicate == NO_PREDICATE) {
            ing.stackPredicate = null
        }
    }

    return canCraft
}
