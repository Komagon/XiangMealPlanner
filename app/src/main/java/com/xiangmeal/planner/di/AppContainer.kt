package com.xiangmeal.planner.di

import android.content.Context
import androidx.room.withTransaction
import com.xiangmeal.planner.ai.AiApiClient
import com.xiangmeal.planner.data.local.AppDatabase
import com.xiangmeal.planner.data.preferences.UserPreferencesRepository
import com.xiangmeal.planner.domain.MealPlanGenerator
import com.xiangmeal.planner.domain.ProcurementEngine

class AppContainer(context: Context) {
    val database: AppDatabase = AppDatabase.getInstance(context)
    val userPreferences: UserPreferencesRepository = UserPreferencesRepository(context)
    val aiApiClient: AiApiClient = AiApiClient()
    val mealPlanGenerator: MealPlanGenerator = MealPlanGenerator(
        recipeDao = database.recipeDao(),
        mealPlanDao = database.mealPlanDao(),
        familyMemberDao = database.familyMemberDao(),
        pantryDao = database.pantryDao(),
        runInTransaction = { block -> database.withTransaction { block() } }
    )
    val procurementEngine: ProcurementEngine = ProcurementEngine(
        mealPlanDao = database.mealPlanDao(),
        recipeDao = database.recipeDao(),
        pantryDao = database.pantryDao(),
        ingredientDao = database.ingredientDao(),
        shoppingDao = database.shoppingDao(),
        runInTransaction = { block -> database.withTransaction { block() } }
    )
}
