package com.xiangmeal.planner.domain

import android.app.SearchManager
import android.content.Context
import android.content.Intent

enum class RecipeSearchPreset(val label: String, val suffix: String) {
    HOME_COOKING("家常菜谱", "家常做法 菜谱"),
    XIANG_STYLE("湘菜做法", "湘菜 做法"),
    SOUP_STYLE("煲汤/清淡", "汤 做法 清淡"),
    VIDEO_GUIDE("视频教程", "做法 视频教程")
}

/**
 * 联网菜谱搜索助手：当本地菜谱库没有匹配到冰箱里的自定义/现有食材时，
 * 调用系统原生网页搜索（ACTION_WEB_SEARCH）查找最新菜谱做法。
 */
object OnlineRecipeSearchHelper {

    fun openWebSearch(context: Context, ingredientsQuery: String, preset: RecipeSearchPreset) {
        val cleaned = ingredientsQuery.trim()
        if (cleaned.isBlank()) return
        val fullQuery = "$cleaned ${preset.suffix}"
        val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(SearchManager.QUERY, fullQuery)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "联网搜索「$cleaned」菜谱").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
