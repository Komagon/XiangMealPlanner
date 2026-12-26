package com.xiangmeal.planner.onboarding

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xiangmeal.planner.data.local.AppDatabase
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.preferences.UserPreferencesRepository
import com.xiangmeal.planner.domain.OnboardingRules
import com.xiangmeal.planner.domain.OnboardingVisibility
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 首启引导闸门在真 DataStore + 真 Room 上的实测：
 * 全新安装出现、开始后中途退出会继续、跳过/完成后不再出现、老用户（已有成员）升级不出现。
 *
 * 说明：项目未引入 compose-ui-test 依赖，本测试覆盖标记位读写与闸门判定，
 * 不渲染 Compose 界面；三步点击流程待真机验证（见 PR 描述）。
 * DataStore 用临时文件注入，不读写真机上的 user_profile_prefs。
 */
@RunWith(AndroidJUnit4::class)
class OnboardingGateTest {

    private lateinit var db: AppDatabase
    private lateinit var prefsFile: File
    private lateinit var repository: UserPreferencesRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        prefsFile = File.createTempFile("onboarding_test", ".preferences_pb", context.cacheDir)
        prefsFile.delete()
        repository = UserPreferencesRepository(
            context = context,
            dataStore = PreferenceDataStoreFactory.create { prefsFile }
        )
    }

    @After
    fun tearDown() {
        db.close()
        prefsFile.delete()
    }

    private suspend fun visibility(): OnboardingVisibility = OnboardingRules.visibility(
        completed = repository.onboardingCompletedFlow.first(),
        memberCount = db.familyMemberDao().getAll().size
    )

    @Test
    fun freshInstallShowsOnboarding() = runBlocking {
        assertNull(repository.onboardingCompletedFlow.first())
        assertEquals(OnboardingVisibility.SHOW, visibility())
    }

    @Test
    fun startedOnboardingResumesAfterMemberCreated() = runBlocking {
        // 引导展示时落「已开始」标记，再建成员后中途退出
        repository.setOnboardingCompleted(false)
        db.familyMemberDao().upsert(FamilyMemberEntity(name = "妈妈"))
        assertEquals(OnboardingVisibility.SHOW, visibility())
        assertFalse(
            OnboardingRules.shouldSealAsCompleted(
                repository.onboardingCompletedFlow.first(),
                db.familyMemberDao().getAll().size
            )
        )
    }

    @Test
    fun skippedOnboardingNeverShowsAgain() = runBlocking {
        repository.setOnboardingCompleted(true)
        assertEquals(OnboardingVisibility.HIDDEN, visibility())
        // 即使成员为空（跳过后没建成员）也不再打扰
        assertTrue(db.familyMemberDao().getAll().isEmpty())
        assertEquals(OnboardingVisibility.HIDDEN, visibility())
    }

    @Test
    fun existingUserUpgradeHidesAndSealsOnboarding() = runBlocking {
        // 老版本升级：无标记位，但已有成员数据
        db.familyMemberDao().upsert(FamilyMemberEntity(name = "爸爸"))
        assertNull(repository.onboardingCompletedFlow.first())
        assertEquals(OnboardingVisibility.HIDDEN, visibility())
        assertTrue(
            OnboardingRules.shouldSealAsCompleted(
                repository.onboardingCompletedFlow.first(),
                db.familyMemberDao().getAll().size
            )
        )
        // MainViewModel 启动时按此封存，之后成员删空也不会冒出引导
        repository.setOnboardingCompleted(true)
        db.familyMemberDao().delete(db.familyMemberDao().getAll().first().id)
        assertEquals(OnboardingVisibility.HIDDEN, visibility())
    }
}
