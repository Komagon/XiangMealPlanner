package com.xiangmeal.planner.ui

import android.content.Context
import android.content.Intent
import com.xiangmeal.planner.data.local.dao.ShoppingItemWithIngredient
import com.xiangmeal.planner.domain.StapleRiceSpec
import com.xiangmeal.planner.ui.viewmodel.DailyPlanMealDisplay
import com.xiangmeal.planner.ui.viewmodel.DailyPlanUiState
import kotlin.math.roundToInt

/**
 * 系统原生分享工具：生成适合发给家人（微信/短信/备忘录等）讨论菜单或代买食材的纯文本。
 */
object ShareHelper {

    fun shareText(context: Context, chooserTitle: String, text: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, chooserTitle)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun formatMealPlanShareText(state: DailyPlanUiState): String {
        val sb = StringBuilder()
        val people = state.householdTarget.activeMemberCount
        val spiceLabel = listOf("清淡", "微辣", "中辣", "重辣")[state.householdTarget.effectiveSpiceLevel.coerceIn(0, 3)]
        val lockText = if (state.isLocked) "已锁定" else "待确认"

        sb.appendLine("【膳时记】${state.date}（${state.selectedTab.label} · $lockText）")
        sb.appendLine("人数：${people}人 | 综合辣度上限：$spiceLabel | 节气：${state.solarTerm.name}")
        if (state.householdTarget.specialNeedSummary.isNotEmpty()) {
            sb.appendLine("兼顾需求：${state.householdTarget.specialNeedSummary.joinToString("、")}")
        }
        sb.appendLine()

        val breakfast = state.meals.filter { it.baseMeal == "BREAKFAST" }
        val lunch = state.meals.filter { it.baseMeal == "LUNCH" }
        val dinner = state.meals.filter { it.baseMeal == "DINNER" }

        if (breakfast.isNotEmpty()) {
            sb.appendLine("■ 早餐")
            breakfast.forEach { meal ->
                val servings = meal.servings.coerceAtLeast(1.0)
                val ingredients = meal.recipe.ingredients.joinToString("、") {
                    "${it.ingredient.name}${(it.ref.grams * servings).roundToInt()}${it.ingredient.unitLabel}"
                }
                sb.appendLine("  · [${meal.recipe.recipe.cuisine}] ${meal.recipe.recipe.name}（${servings.roundToInt()}人份）")
                sb.appendLine("    食材：$ingredients")
            }
            sb.appendLine()
        }

        appendMainMealSection(sb, "午餐", lunch, StapleRiceSpec.LUNCH_WHITE_PER_PERSON, StapleRiceSpec.LUNCH_BROWN_PER_PERSON)
        appendMainMealSection(sb, "晚餐", dinner, StapleRiceSpec.DINNER_WHITE_PER_PERSON, StapleRiceSpec.DINNER_BROWN_PER_PERSON)

        sb.appendLine(
            "全员已核实营养小计：${state.totalCalories.roundToInt()} kcal" +
                (if (state.hasIncompleteNutrition) "（未核实参考值与未知数据未计入，不是完整总量）" else "") +
                " | 蛋白 ${state.totalProtein.roundToInt()}g" +
                " | 碳水 ${state.totalCarbs.roundToInt()}g" +
                " | 脂肪 ${state.totalFat.roundToInt()}g"
        )
        if (state.hasUnverifiedReferenceNutrition) {
            sb.appendLine(
                "未核实参考值（不计入小计）：${state.unverifiedReferenceCalories.roundToInt()} kcal、" +
                    "蛋白 ${state.unverifiedReferenceProtein.roundToInt()}g、碳水 ${state.unverifiedReferenceCarbs.roundToInt()}g、" +
                    "脂肪 ${state.unverifiedReferenceFat.roundToInt()}g"
            )
        }
        sb.append("大家看看有没有想换的菜？确认后我就按这个准备食材啦～")
        return sb.toString()
    }

    private fun appendMainMealSection(
        sb: StringBuilder,
        title: String,
        meals: List<DailyPlanMealDisplay>,
        whitePerPerson: Double,
        brownPerPerson: Double
    ) {
        if (meals.isEmpty()) return
        val soupCount = meals.count { it.slotKey.endsWith("_SOUP") || it.recipe.recipe.dishRole == "SOUP" }
        val dishCount = (meals.size - soupCount).coerceAtLeast(0)
        val summary = if (soupCount > 0) "${dishCount}个菜 ${soupCount}个汤" else "${dishCount}个菜"

        sb.appendLine("■ $title（$summary）")
        var dishIdx = 0
        var soupIdx = 0
        meals.forEach { meal ->
            val isSoup = meal.slotKey.endsWith("_SOUP") || meal.recipe.recipe.dishRole == "SOUP"
            val tag = if (isSoup) {
                soupIdx += 1
                "汤$soupIdx"
            } else {
                dishIdx += 1
                "菜$dishIdx"
            }
            val role = when {
                isSoup -> "汤品"
                meal.recipe.recipe.dishRole == "MEAT" -> "荤"
                meal.recipe.recipe.dishRole == "VEG" -> "素"
                else -> "主"
            }
            val servings = meal.servings.coerceAtLeast(1.0)
            val ingredients = meal.recipe.ingredients.joinToString("、") {
                "${it.ingredient.name}${(it.ref.grams * servings).roundToInt()}${it.ingredient.unitLabel}"
            }
            sb.appendLine("  · $tag [$role·${meal.recipe.recipe.cuisine}] ${meal.recipe.recipe.name}")
            sb.appendLine("    食材：$ingredients")
        }
        val people = meals.maxOfOrNull { it.servings }?.coerceAtLeast(1.0) ?: 1.0
        val white = (whitePerPerson * people).roundToInt()
        val brown = (brownPerPerson * people).roundToInt()
        sb.appendLine("  · 主食（${people.roundToInt()}人统一计算）：大米${white}克 + 糙米${brown}克（共${white + brown}克生米）")
        sb.appendLine()
    }

    fun formatShoppingListShareText(
        items: List<ShoppingItemWithIngredient>,
        daysAhead: Int,
        pendingOnly: Boolean = true
    ): String {
        val targetItems = if (pendingOnly) items.filter { !it.shoppingItem.isPurchased } else items
        if (targetItems.isEmpty()) {
            return "【膳时记】未来 ${daysAhead} 天所需食材家里都已备齐，暂时不用额外买菜啦！"
        }

        val sb = StringBuilder()
        sb.appendLine("【膳时记】未来 $daysAhead 天待买食材清单（共 ${targetItems.size} 项）")
        sb.appendLine("已自动扣减家里现有库存，麻烦顺路帮忙带一下：")
        sb.appendLine()

        val grouped = targetItems.groupBy { it.ingredient.category }
        grouped.forEach { (category, list) ->
            sb.appendLine("■ $category")
            list.forEach { row ->
                val mark = if (row.shoppingItem.isPurchased) "✓" else "□"
                val buyAmount = "${row.shoppingItem.toBuyGrams.roundToInt()}${row.ingredient.unitLabel}"
                val storage = if (row.ingredient.shelfLifeDays <= 3) "（易腐当天买）" else ""
                sb.appendLine("  $mark ${row.ingredient.name}：$buyAmount$storage")
            }
            sb.appendLine()
        }

        sb.append("买好后告诉我，我在 App 里一键勾选入库冰箱～")
        return sb.toString()
    }
}
