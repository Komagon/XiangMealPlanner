package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.preferences.ActivityLevel
import com.xiangmeal.planner.data.preferences.FitnessGoal
import com.xiangmeal.planner.data.preferences.Gender
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.data.preferences.UserProfile
import com.xiangmeal.planner.testutil.member
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import java.util.Random
import kotlin.math.abs

/**
 * 营养计算 L1 测试。
 * 黄金值全部按产品公式手算：BMR = 10×体重 + 6.25×身高 − 5×年龄 + 性别偏移（男 +5 / 女 −161），
 * 热量 = BMR×活动系数 + 目标增减；蛋白 = max(体重×1.1, 热量×蛋白比/4)；脂肪 = 热量×脂肪比/9；
 * 碳水 = max(110, 余量/4)；饮水 = clamp(体重×30, 1200, 3200)。
 */
class NutritionCalculatorTest {

    private val delta = 1e-6

    // 基准男性（默认档案）：BMR = 670 + 1068.75 − 140 + 5 = 1603.75；×1.25 = 2004.6875 → 2005
    private fun assertDefaultMale(t: DailyNutritionTarget) {
        assertEquals(2005.0, t.caloriesKcal, delta)
        assertEquals(100.25, t.proteinGrams, delta)      // max(67×1.1=73.7, 2005×0.20/4)
        assertEquals(55.69444, t.fatGrams, 1e-4)          // 2005×0.25/9
        assertEquals(275.6875, t.carbsGrams, delta)      // (2005 − 401 − 501.25)/4
        assertEquals(25.0, t.fiberGrams, delta)
        assertEquals(2000.0, t.maxSodiumMg, delta)        // 默认 limitCuredMeat=true
        assertEquals(2010, t.waterMl)                     // 67×30
    }

    // ---------- L1 营养计算 ----------

    @Test
    fun `default profile computes 2005 kcal with mifflin st jeor`() {
        assertDefaultMale(NutritionCalculator.calculateTarget(UserProfile()))
    }

    @Test
    fun `female uses minus 161 gender offset`() {
        // BMR = 670 + 1068.75 − 140 − 161 = 1437.75；×1.25 = 1797.1875 → 1797
        val t = NutritionCalculator.calculateTarget(UserProfile(gender = Gender.FEMALE))
        assertEquals(1797.0, t.caloriesKcal, delta)
        assertEquals(89.85, t.proteinGrams, delta)        // max(73.7, 1797×0.20/4)
        assertEquals(49.91667, t.fatGrams, 1e-4)
        assertEquals(247.0875, t.carbsGrams, delta)
    }

    @Test
    fun `activity level multiplies bmr`() {
        assertEquals(2325.0, NutritionCalculator.calculateTarget(UserProfile(activityLevel = ActivityLevel.MODERATE)).caloriesKcal, delta)
        assertEquals(2646.0, NutritionCalculator.calculateTarget(UserProfile(activityLevel = ActivityLevel.HIGH)).caloriesKcal, delta)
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
    fun `adult calories never go below 1100`() {
        // 成人极端低需求：小个子老年女性减脂也会被 1100 kcal 下限托住
        val t = NutritionCalculator.calculateTarget(
            UserProfile(age = 90, heightCm = 150.0, weightKg = 45.0, gender = Gender.FEMALE, fitnessGoal = FitnessGoal.LOSE)
        )
        // BMR = 450 + 937.5 − 450 − 161 = 776.5；×1.25 − 300 = 670.6 → 下限 1100
        assertEquals(1100.0, t.caloriesKcal, delta)
    }

    @Test
    fun `absurd adult measurements are clamped before computing`() {
        // 120 岁 / 30cm 已超出输入范围，按 105 岁 / 40cm 计算：BMR = 2000 + 250 − 525 + 5 = 1730；×1.25 − 300 = 1862.5 → 1863
        val t = NutritionCalculator.calculateTarget(
            UserProfile(age = 120, heightCm = 30.0, weightKg = 200.0, fitnessGoal = FitnessGoal.LOSE)
        )
        assertEquals(1863.0, t.caloriesKcal, delta)
        assertEquals(220.0, t.proteinGrams, delta)          // 体重兜底 200×1.1
        assertTrue(t.carbsGrams >= 110.0)
    }

    // ---------- 阶段 B A-03：特殊人群单独公式 ----------

    @Test
    fun `child under 3 uses schofield weight formula instead of adult floor`() {
        // 2 岁男童 12 kg：Schofield 0~ 段 BMR = 60.9×12 − 54 = 676.8 kcal；×1.25 = 846 kcal
        val t = NutritionCalculator.calculateTarget(
            UserProfile(age = 2, heightCm = 90.0, weightKg = 12.0)
        )
        assertEquals(846.0, t.caloriesKcal, delta)
        assertTrue(t.caloriesKcal < 1100.0)                 // 不再套用成人 1100 kcal 下限
        assertTrue(t.basisNote.contains("Schofield"))
        assertTrue(t.basisNote.contains("未对照儿童参考值核实"))
    }

    @Test
    fun `child calories never go below the schofield bmr when losing weight`() {
        // 同一名 2 岁男童减脂：846 − 300 = 546 低于基础代谢，按基础代谢 676.8 托底
        val t = NutritionCalculator.calculateTarget(
            UserProfile(age = 2, heightCm = 90.0, weightKg = 12.0, fitnessGoal = FitnessGoal.LOSE)
        )
        assertEquals(676.8, t.caloriesKcal, delta)
        assertEquals(33.84, t.proteinGrams, delta)          // max(12×1.1, 676.8×0.20/4)
    }

    @Test
    fun `child age bands follow schofield table`() {
        // 3~ 段：男 22.7W + 495；10~ 段：女 12.2W + 746
        val boy6 = NutritionCalculator.calculateTargetForMember(member(age = 6, gender = Gender.MALE, weightKg = 20.0))
        assertEquals(1186.0, boy6.caloriesKcal, delta)        // 949×1.25=1186.25，输出按产品规则取整
        val girl14 = NutritionCalculator.calculateTargetForMember(member(age = 14, gender = Gender.FEMALE, weightKg = 45.0, activityLevel = ActivityLevel.MODERATE))
        assertEquals(1878.0, girl14.caloriesKcal, delta)        // 1295×1.45=1877.75 → 取整
        // 带「儿童补钙」标签的真实儿童同样以公式为准，不再被 1400 kcal 经验下限抬高
        val tagged = NutritionCalculator.calculateTargetForMember(member(age = 6, gender = Gender.MALE, weightKg = 20.0, specialNeed = "儿童补钙"))
        assertEquals(1186.0, tagged.caloriesKcal, delta)
        assertEquals(1500.0, tagged.maxSodiumMg, delta)
    }

    @Test
    fun `18th birthday switches from schofield to mifflin st jeor`() {
        val at17 = NutritionCalculator.calculateTargetForMember(member(age = 17, weightKg = 60.0))
        assertEquals(2126.0, at17.caloriesKcal, delta)        // (17.5×60 + 651) × 1.25 = 2126.25 → 2126
        val at18 = NutritionCalculator.calculateTargetForMember(member(age = 18, weightKg = 60.0))
        // BMR = 600 + 1068.75 − 90 + 5 = 1583.75；×1.25 = 1979.69 → 1980
        assertEquals(1980.0, at18.caloriesKcal, delta)
        assertTrue(at18.basisNote.startsWith("成人"))
    }

    @Test
    fun `pregnancy uses chinese guideline second trimester increments`() {
        val t = targetFor("孕妇高蛋白叶酸")
        assertEquals(2305.0, t.caloriesKcal, delta)          // 2005 + 300（孕中期）
        assertEquals(1800.0, t.maxSodiumMg, delta)
        assertEquals(28.0, t.fiberGrams, delta)
        // max(67×1.1=73.7, 2305×0.23/4=132.5375) + 15 = 147.5375
        assertEquals(147.5375, t.proteinGrams, 1e-4)
        assertTrue(t.basisNote.contains("未填阶段，按孕中期估算"))
    }

    @Test
    fun `pregnancy stage decides energy and protein increments`() {
        // 《中国孕期妇女膳食指南（2022）》/ DRIs 2013：孕早期 +0/+0，孕中期 +300 kcal/+15 g，孕晚期 +450 kcal/+30 g
        fun target(stage: String) =
            NutritionCalculator.calculateTargetForMember(member(specialNeed = "孕妇营养", pregnancyStage = stage))
        val first = target("孕早期")
        assertEquals(2005.0, first.caloriesKcal, delta)
        assertEquals(115.2875, first.proteinGrams, 1e-4)      // 2005×0.23/4，无额外蛋白
        val second = target("孕中期")
        assertEquals(2305.0, second.caloriesKcal, delta)
        assertEquals(147.5375, second.proteinGrams, 1e-4)
        val third = target("孕晚期")
        assertEquals(2455.0, third.caloriesKcal, delta)
        assertEquals(171.1625, third.proteinGrams, 1e-4)     // 2455×0.23/4=141.1625 + 30
        assertTrue(third.basisNote.contains("孕晚期"))
        assertTrue(third.basisNote.contains("+450"))
        assertTrue(third.basisNote.contains("+30"))
    }

    @Test
    fun `extreme and non finite inputs stay finite and positive`() {
        val t = NutritionCalculator.calculateTarget(
            UserProfile(age = Int.MAX_VALUE, heightCm = Double.NaN, weightKg = Double.POSITIVE_INFINITY)
        )
        // 年龄按 105、身高 170、体重 65 回退：BMR = 650 + 1062.5 − 525 + 5 = 1192.5；×1.25 = 1490.6 → 1491
        assertEquals(1491.0, t.caloriesKcal, delta)
        assertTrue(t.proteinGrams.isFinite() && t.proteinGrams > 0)
        assertTrue(t.carbsGrams.isFinite() && t.carbsGrams > 0)
        assertTrue(t.waterMl in 1200..3200)
        val neg = NutritionCalculator.calculateTarget(UserProfile(age = 0, heightCm = 10.0, weightKg = 0.5, gender = Gender.FEMALE))
        assertTrue(neg.caloriesKcal.isFinite() && neg.caloriesKcal > 0)
        assertTrue(neg.basisNote.contains("边界"))
    }

    @Test
    fun `water is clamped between 1200 and 3200`() {
        assertEquals(1200, NutritionCalculator.calculateTarget(UserProfile(weightKg = 40.0)).waterMl)
        assertEquals(2010, NutritionCalculator.calculateTarget(UserProfile(weightKg = 67.0)).waterMl)
        assertEquals(3200, NutritionCalculator.calculateTarget(UserProfile(weightKg = 150.0)).waterMl)
    }

    // ---------- L1 特殊饮食需求 ----------

    private fun targetFor(specialNeed: String): DailyNutritionTarget =
        NutritionCalculator.calculateTargetForMember(member(specialNeed = specialNeed))

    @Test
    fun `sugar control cuts 100 kcal and raises protein`() {
        val t = targetFor("控糖减脂")
        assertEquals(1905.0, t.caloriesKcal, delta)
        assertEquals(114.3, t.proteinGrams, delta)        // 1905×0.24/4
        assertEquals(59.26667, t.fatGrams, 1e-4)          // 1905×0.28/9
        assertEquals(30.0, t.fiberGrams, delta)
    }

    @Test
    fun `muscle gain adds 150 kcal and uses high protein ratio`() {
        val t = targetFor("增肌高蛋白")
        assertEquals(2155.0, t.caloriesKcal, delta)
        assertEquals(140.075, t.proteinGrams, delta)      // 2155×0.26/4
        assertEquals(52.67778, t.fatGrams, 1e-4)          // 2155×0.22/9
    }

    @Test
    fun `elderly lowers sodium to 1600`() {
        val t = targetFor("老人少盐软烂")
        assertEquals(2005.0, t.caloriesKcal, delta)
        assertEquals(1600.0, t.maxSodiumMg, delta)
        assertEquals(105.2625, t.proteinGrams, delta)      // 2005×0.21/4
    }

    @Test
    fun `adult tagged as child keeps at least 1400 kcal and sodium 1500`() {
        // 成人身材被标成「儿童补钙」时保留原有 1400 kcal 经验下限（真实儿童见下方 Schofield 用例）
        val t = targetFor("儿童补钙")
        assertEquals(2005.0, t.caloriesKcal, delta)        // 成人身材已高于 1400，不改动
        assertEquals(1500.0, t.maxSodiumMg, delta)
        assertEquals(110.275, t.proteinGrams, delta)      // 2005×0.22/4
    }

    @Test
    fun `weak stomach lowers fat ratio and sodium`() {
        val t = targetFor("胃肠偏弱少辣")
        assertEquals(49.01111, t.fatGrams, 1e-4)          // 2005×0.22/9
        assertEquals(1800.0, t.maxSodiumMg, delta)
        assertEquals(100.25, t.proteinGrams, delta)
    }

    @Test
    fun `special need branches are evaluated in priority order`() {
        // 同时包含「控糖」与「增肌」时命中排在前面的控糖分支（−100 而非 +150）
        assertEquals(1905.0, targetFor("控糖增肌").caloriesKcal, delta)
    }

    @Test
    fun `calculateTarget ignores profile special need and uses balanced defaults`() {
        // 档案对象没有 specialNeed 字段，只能走常规均衡分支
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
        // 2005/1900 = 1.0553 → 四舍五入到 0.05 步长 = 1.05
        assertEquals(1.05, NutritionCalculator.estimateMemberPortionFactor(member()), 1e-9)
    }

    @Test
    fun `portion factor for default female is 0_95`() {
        // 1797/1900 = 0.9458 → 0.95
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
        assertEquals(200.5, h.totalTarget.proteinGrams, delta)
        assertEquals(4020, h.totalTarget.waterMl)
        assertEquals(4000.0, h.totalTarget.maxSodiumMg, delta)
        assertEquals(2.10, h.servingMultiplier, 1e-9)
        assertEquals(2.10, h.stapleRiceFactor, 1e-9)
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
        // 控糖成员热量 1905 → 份量系数 1905/1900 = 1.0；主食 1.0×0.80 = 0.80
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

    // ---------- 属性测试（固定种子循环代替 Kotest） ----------

    @Test
    fun `property - random members always produce a physically consistent target`() {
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
            // 成人 1100 kcal 下限；儿童（<18 岁）改用 Schofield 公式，下限为其基础代谢，不再套成人下限
            assertTrue("calories floor at $m", t.caloriesKcal >= (if (m.age < NutritionCalculator.CHILD_AGE_LIMIT) 1.0 else 1100.0) - delta)
            assertTrue("calories finite at $m", t.caloriesKcal.isFinite())
            assertTrue(t.carbsGrams >= 110.0 - delta)
            assertTrue("water clamp", t.waterMl in 1200..3200)
            assertTrue("protein floor", t.proteinGrams >= m.weightKg * 1.1 - delta)
            assertTrue("sodium caps", t.maxSodiumMg in listOf(1500.0, 1600.0, 1800.0, 2000.0, 2300.0))
            // 脂肪严格按比例换算；三大营养素热量之和不应超过目标热量（碳水触底时才会超出）
            val macroKcal = t.proteinGrams * 4 + t.fatGrams * 9 + t.carbsGrams * 4
            assertTrue(macroKcal <= t.caloriesKcal + 1e-3 || abs(t.carbsGrams - 110.0) < delta)
            assertTrue("fat ratio", t.fatGrams > 0 && t.fatGrams < t.caloriesKcal / 9.0 * 0.30)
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
