package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.preferences.ActivityLevel
import com.xiangmeal.planner.data.preferences.FitnessGoal
import com.xiangmeal.planner.data.preferences.Gender
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.data.preferences.UserProfile
import com.xiangmeal.planner.domain.nutrition.PhysiologicalStage
import com.xiangmeal.planner.testutil.member
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

/**
 * 营养计算 L1/L2 测试（V1.2 第2阶段：接入 NutritionStandards 标准库、WS/T 578.1 AMDR、DG 2022 饮水基准与能量平衡校验）。
 * 覆盖技术规范 §13.2 要求的全部 8 类人群场景。
 */
class NutritionCalculatorTest {

    private val delta = 1e-6

    // 基准男性（默认档案）：BMR = 670 + 1068.75 − 140 + 5 = 1603.75；×1.25 = 2004.6875 → 2005
    // AMDR 默认：蛋白 15%、脂肪 25%、碳水 60%；DG 2022 低活动男性饮水 1700 ml
    private fun assertDefaultMale(t: DailyNutritionTarget) {
        assertEquals(PhysiologicalStage.GENERAL_ADULT, t.physiologicalStage)
        assertEquals(2005.0, t.caloriesKcal, delta)
        assertEquals(75.1875, t.proteinGrams, delta)        // 2005×0.15/4
        assertEquals(55.69444, t.fatGrams, 1e-4)            // 2005×0.25/9
        assertEquals(300.75, t.carbsGrams, delta)           // (2005 − 300.75 − 501.25)/4
        assertEquals(25.0, t.fiberGrams, delta)
        assertEquals(2000.0, t.maxSodiumMg, delta)          // 默认 limitCuredMeat=true
        assertEquals(1700, t.waterMl)                       // DG 2022 成年男性低活动基准
        assertEquals(1700, t.waterReferenceMl)
        assertTrue(t.isEstimate)
        assertTrue(t.isEnergyBalanced)
        assertEquals(0.0, t.energyBalanceDiffKcal, 1e-4)
        assertEquals(16, t.micronutrientTargets.size)
    }

    // ---------- §13.2 场景 1 & 2：普通成年男性 / 女性 ----------

    @Test
    fun `default profile computes 2005 kcal with mifflin st jeor and amdr defaults`() {
        val t = NutritionCalculator.calculateTarget(UserProfile())
        assertDefaultMale(t)
        assertEquals(12.0, t.micronutrientTargets["ironMg"]!!.value, delta)
        assertEquals(12.5, t.micronutrientTargets["zincMg"]!!.value, delta)
        assertEquals(400.0, t.micronutrientTargets["folateUg"]!!.value, delta)
        assertTrue(t.waterNote.contains("不含食物中水分"))
    }

    @Test
    fun `female uses minus 161 offset dg 2022 water and distinct micronutrients`() {
        // BMR = 670 + 1068.75 − 140 − 161 = 1437.75；×1.25 = 1797.1875 → 1797
        val male = NutritionCalculator.calculateTarget(UserProfile(gender = Gender.MALE))
        val t = NutritionCalculator.calculateTarget(UserProfile(gender = Gender.FEMALE))
        assertEquals(1797.0, t.caloriesKcal, delta)
        assertEquals(67.3875, t.proteinGrams, delta)        // 1797×0.15/4
        assertEquals(49.91667, t.fatGrams, 1e-4)
        assertEquals(269.55, t.carbsGrams, delta)           // (1797 − 269.55 − 449.25)/4
        assertEquals(1500, t.waterMl)                       // DG 2022 成年女性低活动基准
        assertTrue(t.isEnergyBalanced)
        // 铁、锌等微量营养素不复制成年男性目标
        assertEquals(20.0, t.micronutrientTargets["ironMg"]!!.value, delta)
        assertEquals(7.5, t.micronutrientTargets["zincMg"]!!.value, delta)
        assertNotEquals(
            male.micronutrientTargets["ironMg"]!!.value,
            t.micronutrientTargets["ironMg"]!!.value
        )
    }

    // ---------- §13.2 场景 3 & 4 & 8：低能量 / 高能量 / 不同活动水平 ----------

    @Test
    fun `activity level multiplies bmr and adjusts drinking water reference`() {
        val low = NutritionCalculator.calculateTarget(UserProfile(activityLevel = ActivityLevel.LOW))
        val mod = NutritionCalculator.calculateTarget(UserProfile(activityLevel = ActivityLevel.MODERATE))
        val high = NutritionCalculator.calculateTarget(UserProfile(activityLevel = ActivityLevel.HIGH))
        assertEquals(2005.0, low.caloriesKcal, delta)
        assertEquals(2325.0, mod.caloriesKcal, delta)
        assertEquals(2646.0, high.caloriesKcal, delta)
        assertEquals(1700, low.waterMl)
        assertEquals(2000, mod.waterMl)
        assertEquals(2300, high.waterMl)
    }

    @Test
    fun `fitness goal adds or subtracts calories`() {
        assertEquals(1705.0, NutritionCalculator.calculateTarget(UserProfile(fitnessGoal = FitnessGoal.LOSE)).caloriesKcal, delta)
        assertEquals(2255.0, NutritionCalculator.calculateTarget(UserProfile(fitnessGoal = FitnessGoal.GAIN)).caloriesKcal, delta)
    }

    @Test
    fun `limitCuredMeat false raises sodium cap to 2300`() {
        assertEquals(2300.0, NutritionCalculator.calculateTarget(UserProfile(limitCuredMeat = false)).maxSodiumMg, delta)
    }

    @Test
    fun `adult low energy scenario respects 1100 floor and keeps macro energy balanced`() {
        // 小个子老年女性减脂：被 1100 kcal 下限托住，且宏量总能量严格等于 1100 kcal
        val t = NutritionCalculator.calculateTarget(
            UserProfile(age = 90, heightCm = 150.0, weightKg = 45.0, gender = Gender.FEMALE, fitnessGoal = FitnessGoal.LOSE)
        )
        assertEquals(PhysiologicalStage.OLDER_ADULT, t.physiologicalStage)
        assertEquals(1100.0, t.caloriesKcal, delta)
        assertTrue(t.isEnergyBalanced)
        assertEquals(1100.0, t.macroEnergyKcal, 1e-4)
        assertEquals(15.0, t.micronutrientTargets["vitaminDUg"]!!.value, delta)
    }

    @Test
    fun `adult high energy scenario stays energy balanced`() {
        val t = NutritionCalculator.calculateTarget(
            UserProfile(age = 24, heightCm = 185.0, weightKg = 80.0, activityLevel = ActivityLevel.HIGH, fitnessGoal = FitnessGoal.GAIN)
        )
        assertTrue(t.caloriesKcal > 3000.0)
        assertTrue(t.isEnergyBalanced)
        assertEquals(t.caloriesKcal, t.macroEnergyKcal, 1e-4)
        assertEquals(2300, t.waterMl)
    }

    @Test
    fun `absurd adult measurements are clamped before computing`() {
        // 120 岁 / 30cm → 按 105 岁（老年人，蛋白比 18%）/ 40cm 计算
        // BMR = 2000 + 250 − 525 + 5 = 1730；×1.25 − 300 = 1862.5 → 1863
        val t = NutritionCalculator.calculateTarget(
            UserProfile(age = 120, heightCm = 30.0, weightKg = 200.0, fitnessGoal = FitnessGoal.LOSE)
        )
        assertEquals(PhysiologicalStage.OLDER_ADULT, t.physiologicalStage)
        assertEquals(1863.0, t.caloriesKcal, delta)
        assertEquals(83.835, t.proteinGrams, delta)         // 1863×0.18/4（不再套用 200×1.1）
        assertTrue(t.isEnergyBalanced)
        assertTrue(t.missingProfileHints.isNotEmpty())
    }

    // ---------- §13.2 场景 5：儿童及青少年 ----------

    @Test
    fun `child under 3 uses schofield weight formula instead of adult floor`() {
        // 2 岁男童 12 kg：Schofield 0~ 段 BMR = 60.9×12 − 54 = 676.8 kcal；×1.25 = 846 kcal
        val t = NutritionCalculator.calculateTarget(
            UserProfile(age = 2, heightCm = 90.0, weightKg = 12.0)
        )
        assertEquals(PhysiologicalStage.CHILD_ADOLESCENT, t.physiologicalStage)
        assertEquals(846.0, t.caloriesKcal, delta)
        assertTrue(t.caloriesKcal < 1100.0)
        assertTrue(t.basisNote.contains("Schofield"))
        assertEquals(700, t.waterMl)
        assertEquals(600.0, t.micronutrientTargets["calciumMg"]!!.value, delta)
        assertTrue(t.isEnergyBalanced)
    }

    @Test
    fun `child calories never go below the schofield bmr when losing weight`() {
        val t = NutritionCalculator.calculateTarget(
            UserProfile(age = 2, heightCm = 90.0, weightKg = 12.0, fitnessGoal = FitnessGoal.LOSE)
        )
        assertEquals(676.8, t.caloriesKcal, delta)
        assertEquals(25.38, t.proteinGrams, delta)          // 676.8×0.15/4
        assertTrue(t.isEnergyBalanced)
    }

    @Test
    fun `child age bands follow schofield table`() {
        val boy6 = NutritionCalculator.calculateTargetForMember(member(age = 6, gender = Gender.MALE, weightKg = 20.0))
        assertEquals(1186.0, boy6.caloriesKcal, delta)
        val girl14 = NutritionCalculator.calculateTargetForMember(member(age = 14, gender = Gender.FEMALE, weightKg = 45.0, activityLevel = ActivityLevel.MODERATE))
        assertEquals(1878.0, girl14.caloriesKcal, delta)
        val tagged = NutritionCalculator.calculateTargetForMember(member(age = 6, gender = Gender.MALE, weightKg = 20.0, specialNeed = "儿童补钙"))
        assertEquals(1186.0, tagged.caloriesKcal, delta)
        assertEquals(1500.0, tagged.maxSodiumMg, delta)
    }

    @Test
    fun `18th birthday switches from schofield to mifflin st jeor`() {
        val at17 = NutritionCalculator.calculateTargetForMember(member(age = 17, weightKg = 60.0))
        assertEquals(PhysiologicalStage.CHILD_ADOLESCENT, at17.physiologicalStage)
        assertEquals(2126.0, at17.caloriesKcal, delta)
        val at18 = NutritionCalculator.calculateTargetForMember(member(age = 18, weightKg = 60.0))
        assertEquals(PhysiologicalStage.GENERAL_ADULT, at18.physiologicalStage)
        assertEquals(1980.0, at18.caloriesKcal, delta)
    }

    // ---------- §13.2 场景 6 & 7：老年人 / 孕期 ----------

    @Test
    fun `pregnancy uses chinese guideline stage increments and warns when stage missing`() {
        val t = targetFor("孕妇高蛋白叶酸")
        assertEquals(PhysiologicalStage.PREGNANT_T2, t.physiologicalStage)
        assertEquals(2305.0, t.caloriesKcal, delta)          // 2005 + 300（孕中期）
        assertEquals(1800.0, t.maxSodiumMg, delta)
        assertEquals(28.0, t.fiberGrams, delta)
        assertEquals(101.4375, t.proteinGrams, 1e-4)         // 2305×0.15/4 + 15
        assertEquals(600.0, t.micronutrientTargets["folateUg"]!!.value, delta)
        assertTrue(t.basisNote.contains("未填阶段，按孕中期估算"))
        assertTrue(t.missingProfileHints.any { it.contains("孕期") })
    }

    @Test
    fun `pregnancy stage decides energy and protein increments`() {
        fun target(stage: String) =
            NutritionCalculator.calculateTargetForMember(member(specialNeed = "孕妇营养", pregnancyStage = stage))
        val first = target("孕早期")
        assertEquals(PhysiologicalStage.PREGNANT_T1, first.physiologicalStage)
        assertEquals(2005.0, first.caloriesKcal, delta)
        assertEquals(75.1875, first.proteinGrams, 1e-4)
        val second = target("孕中期")
        assertEquals(PhysiologicalStage.PREGNANT_T2, second.physiologicalStage)
        assertEquals(2305.0, second.caloriesKcal, delta)
        assertEquals(101.4375, second.proteinGrams, 1e-4)
        val third = target("孕晚期")
        assertEquals(PhysiologicalStage.PREGNANT_T3, third.physiologicalStage)
        assertEquals(2455.0, third.caloriesKcal, delta)
        assertEquals(122.0625, third.proteinGrams, 1e-4)     // 2455×0.15/4 + 30
        assertEquals(29.0, third.micronutrientTargets["ironMg"]!!.value, delta)
        assertTrue(third.basisNote.contains("孕晚期"))
    }

    @Test
    fun `extreme and non finite inputs stay finite and positive with hints`() {
        val t = NutritionCalculator.calculateTarget(
            UserProfile(age = Int.MAX_VALUE, heightCm = Double.NaN, weightKg = Double.POSITIVE_INFINITY)
        )
        assertEquals(1491.0, t.caloriesKcal, delta)
        assertTrue(t.proteinGrams.isFinite() && t.proteinGrams > 0)
        assertTrue(t.carbsGrams.isFinite() && t.carbsGrams > 0)
        assertTrue(t.waterMl in 700..2700)
        assertTrue(t.missingProfileHints.isNotEmpty())
        val neg = NutritionCalculator.calculateTarget(UserProfile(age = 0, heightCm = 10.0, weightKg = 0.5, gender = Gender.FEMALE))
        assertTrue(neg.caloriesKcal.isFinite() && neg.caloriesKcal > 0)
        assertTrue(neg.missingProfileHints.isNotEmpty())
    }

    // ---------- L1 特殊饮食需求 ----------

    private fun targetFor(specialNeed: String): DailyNutritionTarget =
        NutritionCalculator.calculateTargetForMember(member(specialNeed = specialNeed))

    @Test
    fun `sugar control cuts 100 kcal and adjusts macro ratios`() {
        val t = targetFor("控糖减脂")
        assertEquals(1905.0, t.caloriesKcal, delta)
        assertEquals(95.25, t.proteinGrams, delta)           // 1905×0.20/4
        assertEquals(59.26667, t.fatGrams, 1e-4)             // 1905×0.28/9
        assertEquals(30.0, t.fiberGrams, delta)
        assertTrue(t.isEnergyBalanced)
    }

    @Test
    fun `muscle gain adds 150 kcal and uses high protein ratio`() {
        val t = targetFor("增肌高蛋白")
        assertEquals(2155.0, t.caloriesKcal, delta)
        assertEquals(118.525, t.proteinGrams, delta)         // 2155×0.22/4
        assertEquals(52.67778, t.fatGrams, 1e-4)             // 2155×0.22/9
        assertTrue(t.isEnergyBalanced)
    }

    @Test
    fun `elderly lowers sodium to 1600 and uses 18 percent protein ratio`() {
        val t = targetFor("老人少盐软烂")
        assertEquals(PhysiologicalStage.OLDER_ADULT, t.physiologicalStage)
        assertEquals(2005.0, t.caloriesKcal, delta)
        assertEquals(1600.0, t.maxSodiumMg, delta)
        assertEquals(90.225, t.proteinGrams, delta)          // 2005×0.18/4
        assertEquals(1000.0, t.micronutrientTargets["calciumMg"]!!.value, delta)
    }

    @Test
    fun `adult tagged as child keeps at least 1400 kcal and sodium 1500`() {
        val t = targetFor("儿童补钙")
        assertEquals(2005.0, t.caloriesKcal, delta)
        assertEquals(1500.0, t.maxSodiumMg, delta)
        assertEquals(75.1875, t.proteinGrams, delta)         // 2005×0.15/4
    }

    @Test
    fun `weak stomach lowers fat ratio and sodium`() {
        val t = targetFor("胃肠偏弱少辣")
        assertEquals(49.01111, t.fatGrams, 1e-4)             // 2005×0.22/9
        assertEquals(1800.0, t.maxSodiumMg, delta)
        assertEquals(75.1875, t.proteinGrams, delta)
    }

    @Test
    fun `special need branches are evaluated in priority order`() {
        assertEquals(1905.0, targetFor("控糖增肌").caloriesKcal, delta)
    }

    @Test
    fun `calculateTarget ignores profile special need and uses balanced defaults`() {
        assertDefaultMale(NutritionCalculator.calculateTarget(UserProfile()))
    }

    @Test
    fun `invalid enum strings fall back to defaults`() {
        val bogus = member().copy(gender = "X", activityLevel = "Y", fitnessGoal = "Z")
        assertDefaultMale(NutritionCalculator.calculateTargetForMember(bogus))
    }

    // ---------- L1 份量系数 ----------

    @Test
    fun `portion factor for default male is 1_05`() {
        assertEquals(1.05, NutritionCalculator.estimateMemberPortionFactor(member()), 1e-9)
    }

    @Test
    fun `portion factor for default female is 0_95`() {
        assertEquals(0.95, NutritionCalculator.estimateMemberPortionFactor(member(gender = Gender.FEMALE)), 1e-9)
    }

    @Test
    fun `portion factor is clamped to 1_45 for very high calorie members`() {
        val big = member(age = 20, heightCm = 180.0, weightKg = 150.0, activityLevel = ActivityLevel.HIGH, goal = FitnessGoal.GAIN)
        assertEquals(4425.0, NutritionCalculator.calculateTargetForMember(big).caloriesKcal, delta)
        assertEquals(1.45, NutritionCalculator.estimateMemberPortionFactor(big), 1e-9)
    }

    @Test
    fun `fallback profile and equivalent member get the same portion factor`() {
        val profile = UserProfile(age = 20, heightCm = 180.0, weightKg = 150.0, activityLevel = ActivityLevel.HIGH, fitnessGoal = FitnessGoal.GAIN)
        val asMember = NutritionCalculator.estimateMemberPortionFactor(
            member(age = 20, heightCm = 180.0, weightKg = 150.0, activityLevel = ActivityLevel.HIGH, goal = FitnessGoal.GAIN)
        )
        val asFallback = NutritionCalculator.calculateHouseholdTarget(emptyList(), profile).servingMultiplier
        assertEquals(asMember, asFallback, 1e-9)
    }

    // ---------- L2 家庭目标 ----------

    @Test
    fun `empty household falls back to profile with single combos`() {
        val h = NutritionCalculator.calculateHouseholdTarget(emptyList(), UserProfile())
        assertEquals(1, h.activeMemberCount)
        assertDefaultMale(h.totalTarget)
        assertEquals(1.05, h.servingMultiplier, 1e-9)
        assertEquals(MealComboPreset.SINGLE, h.recommendedLunchCombo)
        assertEquals(MealComboPreset.SINGLE, h.recommendedDinnerCombo)
        assertEquals(2, h.effectiveSpiceLevel)
        assertTrue(h.anyLimitCuredMeat)
        assertTrue(h.specialNeedSummary.isEmpty())
    }

    @Test
    fun `household sums every active member`() {
        val h = NutritionCalculator.calculateHouseholdTarget(
            listOf(member("甲"), member("乙")), UserProfile()
        )
        assertEquals(2, h.activeMemberCount)
        assertEquals(4010.0, h.totalTarget.caloriesKcal, delta)
        assertEquals(150.375, h.totalTarget.proteinGrams, delta)
        assertEquals(3400, h.totalTarget.waterMl)
        assertEquals(4000.0, h.totalTarget.maxSodiumMg, delta)
        assertEquals(2.10, h.servingMultiplier, 1e-9)
        assertEquals(2.10, h.stapleRiceFactor, 1e-9)
        assertTrue(h.totalTarget.isEnergyBalanced)
    }

    @Test
    fun `inactive members are excluded from totals and count`() {
        val h = NutritionCalculator.calculateHouseholdTarget(
            listOf(member("甲"), member("乙"), member("丙", isActive = false)), UserProfile()
        )
        assertEquals(2, h.activeMemberCount)
        assertEquals(4010.0, h.totalTarget.caloriesKcal, delta)
    }

    @Test
    fun `effective spice is the minimum declared level`() {
        val h = NutritionCalculator.calculateHouseholdTarget(
            listOf(member("甲", maxSpice = 3), member("乙", maxSpice = 1)), UserProfile()
        )
        assertEquals(1, h.effectiveSpiceLevel)
    }

    @Test
    fun `gentle needs force effective spice down to 1`() {
        val needs = listOf("胃肠偏弱少辣", "老人少盐软烂", "儿童补钙")
        needs.forEach { need ->
            val h = NutritionCalculator.calculateHouseholdTarget(
                listOf(member(need, specialNeed = need, maxSpice = 3)), UserProfile()
            )
            assertEquals(need, 1, h.effectiveSpiceLevel)
        }
    }

    @Test
    fun `sugar control members reduce staple rice factor by 20 percent`() {
        val h = NutritionCalculator.calculateHouseholdTarget(
            listOf(member("控糖", specialNeed = "控糖减脂")), UserProfile()
        )
        assertEquals(1.0, h.servingMultiplier, 1e-9)
        assertEquals(0.80, h.stapleRiceFactor, 1e-9)
    }

    @Test
    fun `cured meat limit applies when any member limits it or is elderly or pregnant`() {
        val plain = listOf(member(limitCured = false))
        assertFalse(NutritionCalculator.calculateHouseholdTarget(plain, UserProfile()).anyLimitCuredMeat)
        assertTrue(NutritionCalculator.calculateHouseholdTarget(listOf(member(limitCured = true)), UserProfile()).anyLimitCuredMeat)
        assertTrue(
            NutritionCalculator.calculateHouseholdTarget(
                listOf(member(limitCured = false, specialNeed = "老人少盐软烂")), UserProfile()
            ).anyLimitCuredMeat
        )
        assertTrue(
            NutritionCalculator.calculateHouseholdTarget(
                listOf(member(limitCured = false, specialNeed = "孕妇高蛋白叶酸")), UserProfile()
            ).anyLimitCuredMeat
        )
    }

    @Test
    fun `special need summary is distinct and skips balanced default`() {
        val h = NutritionCalculator.calculateHouseholdTarget(
            listOf(
                member("甲", specialNeed = "控糖减脂"),
                member("乙", specialNeed = "控糖减脂"),
                member("丙", specialNeed = "老人少盐软烂"),
                member("丁", specialNeed = "常规均衡")
            ),
            UserProfile()
        )
        assertEquals(listOf("控糖减脂", "老人少盐软烂"), h.specialNeedSummary)
    }

    // ---------- L2 菜量组合推荐 ----------

    private fun combos(vararg members: com.xiangmeal.planner.data.local.entity.FamilyMemberEntity): Pair<MealComboPreset, MealComboPreset> {
        val h = NutritionCalculator.calculateHouseholdTarget(members.toList(), UserProfile())
        return h.recommendedLunchCombo to h.recommendedDinnerCombo
    }

    @Test
    fun `single normal eater gets single dish combos`() {
        assertEquals(MealComboPreset.SINGLE to MealComboPreset.SINGLE, combos(member()))
    }

    @Test
    fun `single eater with high protein need gets meat and veg`() {
        assertEquals(MealComboPreset.MEAT_VEG to MealComboPreset.MEAT_VEG, combos(member(specialNeed = "增肌高蛋白")))
        assertEquals(MealComboPreset.MEAT_VEG to MealComboPreset.MEAT_VEG, combos(member(specialNeed = "孕妇高蛋白叶酸")))
    }

    @Test
    fun `single eater with gentle or sugar control need gets lighter dinner`() {
        assertEquals(MealComboPreset.MEAT_VEG to MealComboPreset.SINGLE, combos(member(specialNeed = "控糖减脂")))
        assertEquals(MealComboPreset.MEAT_VEG to MealComboPreset.SINGLE, combos(member(specialNeed = "胃肠偏弱少辣")))
    }

    @Test
    fun `two normal eaters get meat and veg twice`() {
        assertEquals(MealComboPreset.MEAT_VEG to MealComboPreset.MEAT_VEG, combos(member("甲"), member("乙")))
    }

    @Test
    fun `two eaters with gentle need or mixed needs get soup at dinner`() {
        assertEquals(
            MealComboPreset.MEAT_VEG to MealComboPreset.TWO_ONE_SOUP,
            combos(member("甲", specialNeed = "老人少盐软烂"), member("乙"))
        )
        assertEquals(
            MealComboPreset.MEAT_VEG to MealComboPreset.TWO_ONE_SOUP,
            combos(member("甲", specialNeed = "控糖减脂"), member("乙", specialNeed = "增肌高蛋白"))
        )
    }

    @Test
    fun `three normal eaters get two dishes and soup twice`() {
        assertEquals(
            MealComboPreset.TWO_ONE_SOUP to MealComboPreset.TWO_ONE_SOUP,
            combos(member("甲"), member("乙"), member("丙"))
        )
    }

    @Test
    fun `three eaters with sugar control get three dishes at dinner`() {
        assertEquals(
            MealComboPreset.TWO_ONE_SOUP to MealComboPreset.THREE_ONE_SOUP,
            combos(member("甲", specialNeed = "控糖减脂"), member("乙"), member("丙"))
        )
    }

    @Test
    fun `four or more eaters get three dishes and soup`() {
        assertEquals(
            MealComboPreset.THREE_ONE_SOUP to MealComboPreset.THREE_ONE_SOUP,
            combos(member("甲"), member("乙"), member("丙"), member("丁"))
        )
        assertEquals(
            MealComboPreset.THREE_ONE_SOUP to MealComboPreset.THREE_ONE_SOUP,
            combos(member("甲"), member("乙"), member("丙"), member("丁"), member("戊"))
        )
    }

    @Test
    fun `combo reason mentions staple adjustment only when sugar control is present`() {
        val withSugar = NutritionCalculator.calculateHouseholdTarget(
            listOf(member("甲", specialNeed = "控糖减脂"), member("乙"), member("丙")), UserProfile()
        )
        val without = NutritionCalculator.calculateHouseholdTarget(
            listOf(member("甲"), member("乙"), member("丙")), UserProfile()
        )
        assertTrue(withSugar.comboRecommendationReason.contains("控糖"))
        assertFalse(without.comboRecommendationReason.contains("主食克重"))
        assertTrue(without.comboRecommendationReason.isNotBlank())
    }

    @Test
    fun `formatFactor trims trailing zeros`() {
        assertEquals("1", NutritionCalculator.formatFactor(1.0))
        assertEquals("1.05", NutritionCalculator.formatFactor(1.05))
        assertEquals("1.1", NutritionCalculator.formatFactor(1.1))
        assertEquals("2.5", NutritionCalculator.formatFactor(2.5))
    }

    // ---------- 属性测试（固定种子循环） ----------

    @Test
    fun `property - random members always produce a physically consistent and energy balanced target`() {
        val rng = Random(20261225L)
        repeat(1000) {
            val m = member(
                gender = Gender.values()[rng.nextInt(2)],
                age = 1 + rng.nextInt(100),
                heightCm = 50.0 + rng.nextInt(160),
                weightKg = 8.0 + rng.nextInt(150),
                activityLevel = ActivityLevel.values()[rng.nextInt(3)],
                goal = FitnessGoal.values()[rng.nextInt(3)],
                limitCured = rng.nextBoolean(),
                specialNeed = SPECIAL_NEED_OPTIONS[rng.nextInt(SPECIAL_NEED_OPTIONS.size)]
            )
            val t = NutritionCalculator.calculateTargetForMember(m)
            assertTrue("calories floor at $m", t.caloriesKcal >= (if (m.age < NutritionCalculator.CHILD_AGE_LIMIT) 1.0 else 1100.0) - delta)
            assertTrue("calories finite at $m", t.caloriesKcal.isFinite())
            assertTrue("protein positive", t.proteinGrams > 0.0)
            assertTrue("carbs non negative", t.carbsGrams >= 0.0)
            assertTrue("water range", t.waterMl in 700..2700)
            assertTrue("sodium caps", t.maxSodiumMg in listOf(1500.0, 1600.0, 1800.0, 2000.0, 2300.0))
            assertTrue("micronutrients count", t.micronutrientTargets.size == 16)
            assertTrue("energy balanced at $m", t.isEnergyBalanced)
            assertEquals(t.caloriesKcal, t.macroEnergyKcal, 1e-3)
            assertTrue("fat ratio", t.fatGrams > 0 && t.fatGrams < t.caloriesKcal / 9.0 * 0.30)
            assertTrue(abs(t.energyBalanceDiffKcal) < 1e-3)
        }
    }

    @Test
    fun `property - random households scale monotonically with member count`() {
        val rng = Random(42L)
        repeat(300) {
            val members = (1..(1 + rng.nextInt(5))).map { i ->
                member(
                    "成员$i", gender = Gender.values()[rng.nextInt(2)], age = (1 + rng.nextInt(90)),
                    weightKg = 20.0 + rng.nextInt(100),
                    specialNeed = SPECIAL_NEED_OPTIONS[rng.nextInt(SPECIAL_NEED_OPTIONS.size)]
                )
            }
            val h = NutritionCalculator.calculateHouseholdTarget(members, UserProfile())
            val hPlusOne = NutritionCalculator.calculateHouseholdTarget(members + member("新增"), UserProfile())
            assertTrue(h.servingMultiplier >= 0.55 * members.size - 1e-9)
            assertTrue("adding a member never shrinks servings", hPlusOne.servingMultiplier >= h.servingMultiplier - 1e-9)
            assertTrue(hPlusOne.totalTarget.caloriesKcal >= h.totalTarget.caloriesKcal)
            assertTrue(h.effectiveSpiceLevel in 0..2)
        }
    }
}
