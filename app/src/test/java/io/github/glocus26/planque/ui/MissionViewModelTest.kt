package io.github.glocus26.planque.ui

import androidx.lifecycle.SavedStateHandle
import io.github.glocus26.planque.domain.GameItems
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameSettings
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.ItemAnswer
import io.github.glocus26.planque.domain.ItemError
import io.github.glocus26.planque.domain.LocationTracker.Event.Moved
import io.github.glocus26.planque.domain.Mission
import io.github.glocus26.planque.domain.MissionReward
import io.github.glocus26.planque.domain.PhoneSenses
import io.github.glocus26.planque.domain.PulseGame
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.SequenceGame
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.TeamEvent
import io.github.glocus26.planque.domain.TeamItems
import io.github.glocus26.planque.domain.Timeline
import io.github.glocus26.planque.ui.mission.MissionUiState.Stage
import io.github.glocus26.planque.ui.mission.MissionViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Fugitif à côté d'une mission à séquence. */
@OptIn(ExperimentalCoroutinesApi::class)
class MissionViewModelTest {

    private val here = GeoPoint(48.85, 2.35)
    private val mission = Mission("m1", Mission.Kind.PUBLIC, Mission.Challenge.SEQUENCE, here)
    private val server = FakeItemRepository().apply { answer = known(listOf(mission)) }
    private val dispatcher = StandardTestDispatcher()
    private val senses = object : PhoneSenses {
        override val motion = true
        override val heading = true
        override val vibration = true
    }
    private lateinit var items: GameItems

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun known(missions: List<Mission>) = ItemAnswer(TeamItems(true, emptyList(), emptyList(), missions))

    private fun TestScope.open(): MissionViewModel {
        val clock = ServerClock(elapsed = { currentTime }, fallback = { currentTime })
        items = GameItems(server, clock, SilentAlerts)
        backgroundScope.launch {
            val timeline = Timeline(0, GameSettings(GameMode.CLASSIC, 45, 5, 5))
            items.follow(Role.FUGITIVE, timeline, MutableStateFlow(Moved(here, 5f)))
        }
        runCurrent()
        return MissionViewModel(SavedStateHandle(mapOf(MissionViewModel.MISSION_ID to "m1")), items, clock, senses)
            .also { runCurrent() }
    }

    private val MissionViewModel.stage get() = state.value.stage
    private val MissionViewModel.sequence get() = (stage as Stage.Playing).game as SequenceGame

    private fun TestScope.win(viewModel: MissionViewModel) {
        viewModel.start()
        repeat(SequenceGame.ROUNDS) {
            runCurrent()
            assertTrue(viewModel.state.value.showing)
            advanceTimeBy(10_000)
            viewModel.sequence.steps.forEach(viewModel::press)
        }
        runCurrent()
    }

    @Test
    fun `winning the game brings the reward`() = runTest(dispatcher) {
        val viewModel = open()
        server.answer = known(emptyList()).copy(reward = MissionReward.TEAM_WIDE_CIRCLE)
        win(viewModel)
        assertEquals(Stage.Won(MissionReward.TEAM_WIDE_CIRCLE), viewModel.stage)
        assertEquals("finish m1", server.requests.last())
    }

    @Test
    fun `a lost answer can be sent again without playing`() = runTest(dispatcher) {
        val viewModel = open()
        server.answer = ItemAnswer(items = null, error = ItemError.NETWORK)
        win(viewModel)
        assertEquals(Stage.Refused(ItemError.NETWORK), viewModel.stage)
        server.answer = known(emptyList()).copy(reward = MissionReward.SCAN)
        viewModel.send()
        runCurrent()
        assertEquals(Stage.Won(MissionReward.SCAN), viewModel.stage)
    }

    @Test
    fun `a mistake makes the player wait`() = runTest(dispatcher) {
        val viewModel = open()
        viewModel.start()
        advanceTimeBy(10_000)
        viewModel.press((viewModel.sequence.steps[0] + 1) % SequenceGame.PADS)
        runCurrent()
        assertEquals(Stage.Lost, viewModel.stage)
        assertEquals(15, viewModel.state.value.retrySeconds)
        viewModel.start()
        runCurrent()
        assertEquals(Stage.Lost, viewModel.stage)
        advanceTimeBy(15_001)
        viewModel.start()
        runCurrent()
        assertTrue(viewModel.stage is Stage.Playing)
    }

    @Test
    fun `stops when the mission is taken or the game is over`() = runTest(dispatcher) {
        val viewModel = open()
        viewModel.start()
        server.answer = known(emptyList())
        items.on(TeamEvent.MissionWon(Role.HUNTER))
        runCurrent()
        assertEquals(Stage.Taken, viewModel.stage)

        val closed = MissionViewModel(
            SavedStateHandle(mapOf(MissionViewModel.MISSION_ID to "other")),
            items,
            ServerClock(elapsed = { currentTime }, fallback = { currentTime }),
            senses,
        )
        runCurrent()
        assertNull(closed.state.value.mission)
    }

    @Test
    fun `training needs no game, never waits and sends nothing`() = runTest(dispatcher) {
        val clock = ServerClock(elapsed = { currentTime }, fallback = { currentTime })
        val viewModel = MissionViewModel(
            SavedStateHandle(mapOf(MissionViewModel.TRAINING to "SEQUENCE")),
            GameItems(server, clock, SilentAlerts),
            clock,
            senses,
        )
        viewModel.start()
        advanceTimeBy(10_000)
        viewModel.press((viewModel.sequence.steps[0] + 1) % SequenceGame.PADS)
        runCurrent()
        assertEquals(Stage.Lost, viewModel.stage)
        assertEquals(0, viewModel.state.value.retrySeconds)

        win(viewModel)
        assertTrue(viewModel.stage is Stage.Practiced)
        viewModel.start()
        runCurrent()
        assertTrue(viewModel.stage is Stage.Playing)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `a bomb left alone explodes after a minute`() = runTest(dispatcher) {
        server.answer = known(listOf(mission.copy(challenge = Mission.Challenge.DEFUSE)))
        val viewModel = open()
        viewModel.start()
        advanceTimeBy(30_100)
        assertEquals(30, viewModel.state.value.progress?.secondsLeft)
        advanceTimeBy(30_000)
        assertEquals(Stage.Lost, viewModel.stage)
    }

    @Test
    fun `a silent code is transmitted digit by digit, then entered`() = runTest(dispatcher) {
        server.answer = known(listOf(mission.copy(challenge = Mission.Challenge.PULSE)))
        val viewModel = open()
        viewModel.start()
        runCurrent()
        assertTrue(viewModel.state.value.showing)
        val game = (viewModel.stage as Stage.Playing).game as PulseGame
        viewModel.enterDigit(1)
        assertTrue(game.entered.isEmpty())
        val heard = mutableListOf<Int>()
        backgroundScope.launch { viewModel.state.collect { state -> state.litPad?.let(heard::add) } }
        advanceTimeBy(20_000)
        assertEquals(listOf(0, 1, 2, 3), heard)
        server.answer = known(emptyList()).copy(reward = MissionReward.SCAN)
        game.code.forEach(viewModel::enterDigit)
        runCurrent()
        assertEquals(Stage.Won(MissionReward.SCAN), viewModel.stage)
    }

    @Test
    fun `a wrong answer to the special mission waits, a lost one can be sent again`() = runTest(dispatcher) {
        val special = Mission("m1", Mission.Kind.SPECIAL, Mission.Challenge.QUESTION, here)
        server.answer = known(listOf(special))
        val viewModel = open()
        viewModel.start()
        server.answer = known(listOf(special)).copy(error = ItemError.WRONG_ANSWER)
        viewModel.answer(" 1898 ")
        runCurrent()
        assertEquals("answer m1 1898", server.requests.last())
        assertEquals(Stage.Lost, viewModel.stage)
        assertTrue(viewModel.state.value.retrySeconds > 0)

        advanceTimeBy(15_001)
        viewModel.start()
        server.answer = ItemAnswer(items = null, error = ItemError.NETWORK)
        viewModel.answer("1897")
        runCurrent()
        assertEquals(Stage.Refused(ItemError.NETWORK), viewModel.stage)
        server.answer = known(emptyList()).copy(reward = MissionReward.EXIT)
        viewModel.send()
        runCurrent()
        assertEquals("answer m1 1897", server.requests.last())
        assertEquals(Stage.Won(MissionReward.EXIT), viewModel.stage)
    }
}
