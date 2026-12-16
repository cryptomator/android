package org.cryptomator.data.cloud.protondrive

import android.content.Context
import android.util.LruCache
import org.cryptomator.domain.ProtonDriveCloud
import org.cryptomator.domain.exception.CloudNodeAlreadyExistsException
import org.cryptomator.domain.exception.NetworkConnectionException
import org.cryptomator.domain.exception.authentication.WrongCredentialsException
import org.cryptomator.domain.usecases.ProgressAware
import org.cryptomator.domain.usecases.cloud.DataSource
import org.cryptomator.util.Optional
import org.hamcrest.CoreMatchers.`is`
import org.hamcrest.MatcherAssert.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.MockedConstruction
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import me.proton.drive.sdk.ProtonDriveSdkException
import me.proton.drive.sdk.ProtonSdkError
import me.proton.drive.sdk.entity.NodeUid

class ProtonDriveCloudContentRepositoryTest {

	private val cloud = ProtonDriveCloud.aProtonDriveCloud().withId(1L).withUserId("userId").withUsername("user@proton.me").build()
	private val gateway = mock<ProtonDriveGateway>()
	@Volatile
	private var now = 0L

	private lateinit var lruCaches: MockedConstruction<LruCache<*, *>>
	private lateinit var inTest: ProtonDriveCloudContentRepository
	private lateinit var root: ProtonDriveFolder

	@BeforeEach
	fun setup() {
		lruCaches = mapBackedLruCaches()
		whenever(gateway.myFilesFolder()).thenReturn(ROOT)
		whenever(gateway.events(any(), anyOrNull())).thenReturn(ProtonDriveEvents(CURSOR, emptySet(), false))
		inTest = ProtonDriveCloudContentRepository(cloud, { gateway }, mock<Context>(), { now })
		root = inTest.root(cloud)
	}

	@AfterEach
	fun tearDown() {
		lruCaches.close()
	}

	@Test
	fun testResolvingANestedPathListsEachParentOnceAndCachesTheSiblings() {
		whenever(gateway.children(ROOT_UID)).thenReturn(listOf(folder("aUid", ROOT_UID, "a"), folder("xUid", ROOT_UID, "x")))
		whenever(gateway.children("aUid")).thenReturn(listOf(folder("bUid", "aUid", "b"), folder("cUid", "aUid", "c")))
		val a = inTest.folder(root, "a")

		assertThat(inTest.exists(inTest.folder(a, "b")), `is`(true))
		assertThat(inTest.exists(inTest.folder(a, "c")), `is`(true))
		assertThat(inTest.exists(inTest.folder(root, "x")), `is`(true))

		verify(gateway, times(1)).children(ROOT_UID)
		verify(gateway, times(1)).children("aUid")
	}

	@Test
	fun testListSkipsTrashedNodes() {
		whenever(gateway.children(ROOT_UID)).thenReturn(listOf(file("fUid", ROOT_UID, "f"), file("gUid", ROOT_UID, "g", isTrashed = true)))

		val names = inTest.list(root).map { it.name }

		assertThat(names, `is`(listOf("f")))
		assertThat(inTest.exists(inTest.file(root, "g")), `is`(false))
	}

	@Test
	fun testCreateInMissingParentCreatesTheParentFirst() {
		whenever(gateway.children(ROOT_UID)).thenReturn(emptyList())
		whenever(gateway.createFolder(ROOT_UID, "parent")).thenReturn(folder("parentUid", ROOT_UID, "parent"))
		whenever(gateway.createFolder("parentUid", "child")).thenReturn(folder("childUid", "parentUid", "child"))

		val created = inTest.create(inTest.folder(inTest.folder(root, "parent"), "child"))

		assertThat(created.path, `is`("/parent/child"))
		val order = inOrder(gateway)
		order.verify(gateway).createFolder(ROOT_UID, "parent")
		order.verify(gateway).createFolder("parentUid", "child")
	}

	@Test
	fun testNameConflictIsReportedWithTheNodesName() {
		whenever(gateway.createFolder(ROOT_UID, "folder")).thenThrow(nameConflict())

		val exception = assertThrows(CloudNodeAlreadyExistsException::class.java) { inTest.create(inTest.folder(root, "folder")) }

		assertThat(exception.message, `is`("folder"))
	}

	@Test
	fun testWritingANewFileUploadsIt() {
		whenever(gateway.children(ROOT_UID)).thenReturn(emptyList())
		whenever(gateway.upload(eq(ROOT_UID), eq("file"), eq(3L), anyOrNull(), any(), any())).thenReturn(file("fileUid", ROOT_UID, "file"))

		val written = inTest.write(inTest.file(root, "file"), dataSource(), ProgressAware.NO_OP_PROGRESS_AWARE_UPLOAD, false, 3L)

		assertThat(written.path, `is`("/file"))
		verify(gateway, never()).uploadRevision(any(), any(), anyOrNull(), any(), any())
	}

	@Test
	fun testReplacingAnExistingFileUploadsARevision() {
		val existing = file("fileUid", ROOT_UID, "file")
		whenever(gateway.children(ROOT_UID)).thenReturn(listOf(existing))
		whenever(gateway.node("fileUid")).thenReturn(existing)
		whenever(gateway.uploadRevision(any(), eq(3L), anyOrNull(), any(), any())).thenReturn(existing)

		inTest.write(inTest.file(root, "file"), dataSource(), ProgressAware.NO_OP_PROGRESS_AWARE_UPLOAD, true, 3L)

		verify(gateway).uploadRevision(argThat { uid == "fileUid" }, eq(3L), anyOrNull(), any(), any())
		verify(gateway, never()).upload(any(), any(), any(), anyOrNull(), any(), any())
	}

	@Test
	fun testWritingAnExistingFileWithoutReplaceIsRejected() {
		val existing = file("fileUid", ROOT_UID, "file")
		whenever(gateway.children(ROOT_UID)).thenReturn(listOf(existing))
		whenever(gateway.node("fileUid")).thenReturn(existing)

		val exception = assertThrows(CloudNodeAlreadyExistsException::class.java) {
			inTest.write(inTest.file(root, "file"), dataSource(), ProgressAware.NO_OP_PROGRESS_AWARE_UPLOAD, false, 3L)
		}

		assertThat(exception.message, `is`("file"))
		verify(gateway, never()).upload(any(), any(), any(), anyOrNull(), any(), any())
		verify(gateway, never()).uploadRevision(any(), any(), anyOrNull(), any(), any())
	}

	@Test
	fun testMoveEvictsTheSourcePath() {
		val source = file("aUid", ROOT_UID, "a")
		val moved = file("aUid", ROOT_UID, "b")
		whenever(gateway.children(ROOT_UID)).thenReturn(listOf(source), listOf(moved))
		whenever(gateway.move(any(), eq(ROOT_UID), eq("b"))).thenReturn(moved)

		val result = inTest.move(inTest.file(root, "a"), inTest.file(root, "b"))

		assertThat(result.path, `is`("/b"))
		assertThat(inTest.exists(inTest.file(root, "a")), `is`(false))
		verify(gateway, times(2)).children(ROOT_UID)
	}

	@Test
	fun testDeleteMovesTheNodeToTheTrash() {
		whenever(gateway.children(ROOT_UID)).thenReturn(listOf(file("aUid", ROOT_UID, "a")))

		inTest.delete(inTest.file(root, "a"))

		verify(gateway).trash("aUid")
	}

	@Test
	fun testUpdatedNodeEvictsItsCachedPath() {
		whenever(gateway.children(ROOT_UID)).thenReturn(listOf(folder("aUid", ROOT_UID, "a")))
		whenever(gateway.events(SCOPE, CURSOR)).thenReturn(ProtonDriveEvents("nextCursor", setOf("aUid"), false))
		val a = inTest.folder(root, "a")
		inTest.exists(a)

		now += ProtonDriveLimits.EVENT_SYNC_INTERVAL_MILLIS
		inTest.exists(a)

		verify(gateway, times(2)).children(ROOT_UID)
	}

	@Test
	fun testResetRequiredClearsTheCache() {
		whenever(gateway.children(ROOT_UID)).thenReturn(listOf(folder("aUid", ROOT_UID, "a")))
		whenever(gateway.events(SCOPE, CURSOR)).thenReturn(ProtonDriveEvents("nextCursor", emptySet(), true))
		val a = inTest.folder(root, "a")
		inTest.exists(a)

		now += ProtonDriveLimits.EVENT_SYNC_INTERVAL_MILLIS
		inTest.exists(a)

		verify(gateway, times(2)).children(ROOT_UID)
	}

	@Test
	fun testFailingEventsClearTheCache() {
		whenever(gateway.children(ROOT_UID)).thenReturn(listOf(folder("aUid", ROOT_UID, "a")))
		whenever(gateway.events(SCOPE, CURSOR)).thenThrow(RuntimeException("events failed"))
		val a = inTest.folder(root, "a")
		inTest.exists(a)

		now += ProtonDriveLimits.EVENT_SYNC_INTERVAL_MILLIS
		inTest.exists(a)

		verify(gateway, times(2)).children(ROOT_UID)
	}

	@Test
	fun testEventsAreReadAtMostOncePerInterval() {
		whenever(gateway.children(ROOT_UID)).thenReturn(emptyList())

		inTest.list(root)
		inTest.list(root)
		now = ProtonDriveLimits.EVENT_SYNC_INTERVAL_MILLIS - 1
		inTest.list(root)
		verify(gateway, times(1)).events(any(), anyOrNull())

		now = ProtonDriveLimits.EVENT_SYNC_INTERVAL_MILLIS
		inTest.list(root)
		verify(gateway, times(2)).events(any(), anyOrNull())
		verify(gateway).events(SCOPE, CURSOR)
	}

	@Test
	fun testOperationArrivingWhileEventsAreReadWaitsForThem() {
		val a = inTest.folder(root, "a")
		whenever(gateway.children(ROOT_UID)).thenReturn(listOf(folder("aUid", ROOT_UID, "a")), emptyList())
		assertThat(inTest.exists(a), `is`(true))
		val eventsEntered = CountDownLatch(1)
		val releaseEvents = CountDownLatch(1)
		whenever(gateway.events(SCOPE, CURSOR)).thenAnswer {
			eventsEntered.countDown()
			assertThat(releaseEvents.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), `is`(true))
			ProtonDriveEvents("nextCursor", setOf("aUid"), false)
		}
		now += ProtonDriveLimits.EVENT_SYNC_INTERVAL_MILLIS

		val syncing = start { inTest.exists(a) }
		assertThat(eventsEntered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), `is`(true))
		val arriving = start { inTest.exists(a) }
		awaitWaitingOrDone(arriving.thread)
		releaseEvents.countDown()

		assertThat(syncing.get(), `is`(false))
		// it would still see the evicted folder if it hadn't waited for the events
		assertThat(arriving.get(), `is`(false))
		verify(gateway, times(1)).events(SCOPE, CURSOR)
	}

	@Test
	fun testListingThatOverlapsAnEventInvalidationIsNotCached() {
		whenever(gateway.events(SCOPE, CURSOR)).thenReturn(ProtonDriveEvents("nextCursor", setOf("aUid"), false))
		assertThat(inTest.exists(root), `is`(true))
		val listingEntered = CountDownLatch(1)
		val releaseListing = CountDownLatch(1)
		val listings = AtomicInteger()
		whenever(gateway.children(ROOT_UID)).thenAnswer {
			if (listings.incrementAndGet() == 1) {
				listingEntered.countDown()
				assertThat(releaseListing.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), `is`(true))
				listOf(folder("aUid", ROOT_UID, "a"))
			} else {
				emptyList()
			}
		}

		val listing = start { inTest.list(root).map { it.name } }
		assertThat(listingEntered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), `is`(true))
		now += ProtonDriveLimits.EVENT_SYNC_INTERVAL_MILLIS
		// reads the event for the folder while the listing that still contains it is in flight
		assertThat(inTest.exists(inTest.folder(root, "x")), `is`(false))
		releaseListing.countDown()

		assertThat(listing.get(), `is`(listOf("a")))
		assertThat(inTest.exists(inTest.folder(root, "a")), `is`(false))
		verify(gateway, times(3)).children(ROOT_UID)
	}

	@Test
	fun testClockGoingBackReadsTheEventsAgain() {
		whenever(gateway.children(ROOT_UID)).thenReturn(emptyList())
		now = 2 * ProtonDriveLimits.EVENT_SYNC_INTERVAL_MILLIS
		inTest.list(root)

		now -= 1
		inTest.list(root)

		verify(gateway, times(2)).events(any(), anyOrNull())
	}

	@Test
	fun testIoFailureWhileListingIsANetworkFailure() {
		whenever(gateway.children(ROOT_UID)).thenAnswer { throw IOException("connection reset") }

		assertThrows(NetworkConnectionException::class.java) { inTest.list(root) }
	}

	@Test
	fun testIoFailureWhileDownloadingIsANetworkFailure() {
		whenever(gateway.children(ROOT_UID)).thenReturn(listOf(file("fUid", ROOT_UID, "f")))
		whenever(gateway.download(any(), any(), any())).thenAnswer { throw IOException("connection reset") }

		assertThrows(NetworkConnectionException::class.java) { inTest.read(inTest.file(root, "f"), ByteArrayOutputStream(), ProgressAware.NO_OP_PROGRESS_AWARE_DOWNLOAD) }
	}

	@Test
	fun testIoFailureInsideAnSdkFailureIsANetworkFailure() {
		whenever(gateway.createFolder(ROOT_UID, "folder")).thenThrow(RuntimeException(IOException("connection reset")))

		assertThrows(NetworkConnectionException::class.java) { inTest.create(inTest.folder(root, "folder")) }
	}

	@Test
	fun testAuthenticationExceptionReachesTheCallerUnchanged() {
		val failure = WrongCredentialsException(cloud)
		whenever(gateway.children(ROOT_UID)).thenThrow(failure)

		val thrown = assertThrows(WrongCredentialsException::class.java) { inTest.list(root) }

		assertSame(failure, thrown)
	}

	private fun <T> start(block: () -> T): Started<T> {
		val task = FutureTask(Callable { block() })
		val thread = Thread(task)
		thread.start()
		return Started(task, thread)
	}

	/**
	 * Waits until [thread] is parked, as it is when it waits for the events, or has finished.
	 */
	private fun awaitWaitingOrDone(thread: Thread) {
		val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS)
		while (thread.state != Thread.State.WAITING && thread.state != Thread.State.TERMINATED) {
			assertThat(System.nanoTime() < deadline, `is`(true))
			Thread.sleep(1)
		}
	}

	private class Started<T>(private val task: FutureTask<T>, val thread: Thread) {

		fun get(): T {
			return task.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
		}
	}

	private fun dataSource(): DataSource {
		val data = mock<DataSource>()
		whenever(data.open(any())).thenReturn(ByteArrayInputStream(byteArrayOf(1, 2, 3)))
		whenever(data.modifiedDate(any())).thenReturn(Optional.empty())
		return data
	}

	private fun nameConflict(): ProtonDriveSdkException {
		val error = ProtonSdkError(
			message = "conflict",
			type = "type",
			domain = ProtonSdkError.ErrorDomain.BusinessLogic,
			primaryCode = null,
			secondaryCode = null,
			context = null,
			innerError = null,
			additionalData = ProtonSdkError.Data.NodeNameConflict(false, NodeUid("volume~conflict"), null)
		)
		return ProtonDriveSdkException("conflict", null, error)
	}

	private fun folder(uid: String, parentUid: String, name: String): ProtonNodeInfo {
		return ProtonNodeInfo(uid, parentUid, name, true, null, null, null, false, SCOPE)
	}

	private fun file(uid: String, parentUid: String, name: String, isTrashed: Boolean = false): ProtonNodeInfo {
		return ProtonNodeInfo(uid, parentUid, name, false, 3L, null, "${uid}Revision", isTrashed, SCOPE)
	}

	companion object {

		private const val ROOT_UID = "rootUid"
		private const val SCOPE = "scope"
		private const val CURSOR = "cursor"
		private const val TIMEOUT_SECONDS = 10L
		private val ROOT = ProtonNodeInfo(ROOT_UID, null, "", true, null, null, null, false, SCOPE)
	}
}
