package com.xiangmeal.planner.domain

import java.time.LocalDate

data class SolarTermInfo(
    val name: String,
    val season: String,
    val month: Int,
    val startDay: Int,
    val advice: String,
    val keywords: List<String>
)

/**
 * 二十四节气查询与饮食养生推荐工具
 */
object SolarTermHelper {

    val ALL_TERMS: List<SolarTermInfo> = listOf(
        SolarTermInfo("小寒", "冬", 1, 5, "宜温热滋补、热汤暖身，少食生冷", listOf("温补", "炖", "汤", "羊肉", "牛肉", "排骨", "萝卜", "暖冬")),
        SolarTermInfo("大寒", "冬", 1, 20, "宜补肾防寒、温润养胃，注意控盐控油", listOf("温补", "炖", "汤", "萝卜", "牛肉", "排骨", "山药", "暖冬")),
        SolarTermInfo("立春", "春", 2, 4, "宜升发阳气、清淡护肝，多吃春菜嫩芽", listOf("清鲜", "菜薹", "芹菜", "青菜", "蒜苗", "清淡", "春")),
        SolarTermInfo("雨水", "春", 2, 19, "宜健脾祛湿、少酸增甘，忌油腻重辣", listOf("健脾", "山药", "红薯", "粥", "清淡", "汤", "蒸")),
        SolarTermInfo("惊蛰", "春", 3, 5, "宜清淡养肝、润燥生津，适度补蛋白", listOf("清蒸", "清淡", "豆腐", "鱼", "芹菜", "香菇")),
        SolarTermInfo("春分", "春", 3, 20, "宜阴阳平衡、荤素均衡，多吃时令绿叶菜", listOf("均衡", "西兰花", "菜薹", "豆腐", "蒸", "汤")),
        SolarTermInfo("清明", "春", 4, 4, "宜柔肝清补、清淡少辣，忌燥热发物", listOf("清鲜", "清蒸", "竹笋", "空心菜", "豆腐", "汤")),
        SolarTermInfo("谷雨", "春", 4, 20, "宜健脾祛湿、清热利水，迎接初夏", listOf("祛湿", "冬瓜", "莲藕", "汤", "山药", "清淡")),
        SolarTermInfo("立夏", "夏", 5, 5, "宜养心安神、清淡开胃，补水补钾", listOf("清爽", "番茄", "冬瓜", "丝瓜", "清蒸", "凉拌", "酸")),
        SolarTermInfo("小满", "夏", 5, 21, "宜清热利湿、少油清爽，避免重油重辣", listOf("祛湿", "冬瓜", "空心菜", "清蒸", "豆腐", "汤")),
        SolarTermInfo("芒种", "夏", 6, 5, "宜清暑化湿、补充优质蛋白与水分", listOf("清爽", "番茄", "虾", "鱼", "冬瓜", "清炒")),
        SolarTermInfo("夏至", "夏", 6, 21, "宜消暑生津、酸辣开胃不过度，防湿热", listOf("消暑", "冬瓜", "番茄", "擂茄子", "空心菜", "酸辣", "凉拌")),
        SolarTermInfo("小暑", "夏", 7, 7, "宜清热消暑、健脾益气，多吃瓜类蔬菜", listOf("消暑", "冬瓜", "莲藕", "汤", "清蒸", "番茄")),
        SolarTermInfo("大暑", "夏", 7, 22, "宜解暑补水、清淡补蛋白，少吃油炸", listOf("消暑", "冬瓜", "番茄", "虾", "鱼", "清爽", "汤")),
        SolarTermInfo("立秋", "秋", 8, 7, "宜清热润燥、平补脾胃，少辛增酸", listOf("润燥", "莲藕", "山药", "百合", "番茄", "蒸", "汤")),
        SolarTermInfo("处暑", "秋", 8, 23, "宜滋阴润肺、清润不腻，适度喝汤", listOf("润燥", "莲藕", "排骨", "白萝卜", "山药", "汤")),
        SolarTermInfo("白露", "秋", 9, 7, "宜润肺防燥、温和滋养，忌过辣伤阴", listOf("润燥", "山药", "莲藕", "白萝卜", "蒸", "汤")),
        SolarTermInfo("秋分", "秋", 9, 22, "宜平补润燥、均衡三餐，兼顾纤维与蛋白", listOf("均衡", "山药", "西兰花", "香菇", "豆腐", "蒸")),
        SolarTermInfo("寒露", "秋", 10, 8, "宜养阴润燥、渐进温补，少吃冰冷生食", listOf("温润", "莲藕", "排骨", "山药", "牛肉", "汤")),
        SolarTermInfo("霜降", "秋", 10, 23, "宜平补益气、暖胃护脾，适当增加根茎类", listOf("暖胃", "红薯", "山药", "白萝卜", "牛肉", "炖", "汤")),
        SolarTermInfo("立冬", "冬", 11, 7, "宜温补藏精、热汤驱寒，注意控盐控油", listOf("温补", "炖", "汤", "牛肉", "排骨", "白萝卜", "红薯")),
        SolarTermInfo("小雪", "冬", 11, 22, "宜温热益肾、清润防内火，多搭萝卜白菜", listOf("温补", "白萝卜", "牛肉", "豆腐", "排骨", "汤")),
        SolarTermInfo("大雪", "冬", 12, 7, "宜进补御寒、温中散寒，搭配时令绿叶菜", listOf("温补", "炖", "汤", "排骨", "牛肉", "白萝卜", "腊")),
        SolarTermInfo("冬至", "冬", 12, 21, "宜温补御寒、滋阴润燥，多喝热汤暖胃", listOf("温补", "炖", "汤", "排骨", "牛肉", "白萝卜", "莲藕", "暖冬"))
    )

    fun getSolarTerm(date: LocalDate): SolarTermInfo {
        val month = date.monthValue
        val day = date.dayOfMonth
        val sorted = ALL_TERMS.sortedBy { it.month * 100 + it.startDay }
        val key = month * 100 + day
        return sorted.lastOrNull { it.month * 100 + it.startDay <= key } ?: sorted.last()
    }

    fun matchesRecipe(term: SolarTermInfo, solarTermTags: String, recipeName: String, flavorTag: String, tip: String): Boolean {
        if (solarTermTags.contains(term.name) || solarTermTags.contains(term.season)) return true
        val combined = "$recipeName $flavorTag $tip"
        return term.keywords.any { combined.contains(it) }
    }
}
