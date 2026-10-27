package com.rnappauth.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which Auth Tab result reaches which launch. A newer launch replaces an older one in the same
 * activity; the older tab's result can arrive before the newer launch's intent or after its tab opened.
 */
class AuthTabResultKeysTest {
  @Test
  fun aResultUnderTheCurrentKeyIsTakenCancelIncluded() {
    val keys = AuthTabResultKeys()
    val key = keys.next("a")
    assertTrue(keys.accepts(key))
  }

  @Test
  fun anOlderResultBeforeTheNewerLaunchsIntentIsTheOlderLaunchsOwn() {
    // The older launch still owns the activity, so its own result is taken; the newer launch then
    // replaces it, and the activity drops that result with it.
    val keys = AuthTabResultKeys()
    val older = keys.next("a")
    assertTrue(keys.accepts(older))
    keys.release()
    assertFalse(keys.accepts(older))
    val newer = keys.next("b")
    assertFalse(keys.accepts(older))
    assertTrue(keys.accepts(newer))
  }

  @Test
  fun anOlderResultBetweenTheNewerIntentAndItsTabIsDropped() {
    val keys = AuthTabResultKeys()
    val older = keys.next("a")
    keys.release()
    assertFalse(keys.accepts(older))
    assertNull(keys.current)
  }

  @Test
  fun anOlderResultAfterTheNewerTabOpenedIsDropped() {
    val keys = AuthTabResultKeys()
    val older = keys.next("a")
    keys.release()
    val newer = keys.next("b")
    assertFalse(keys.accepts(older))
    assertTrue(keys.accepts(newer))
  }

  @Test
  fun aReusedStateStillGetsAKeyOfItsOwn() {
    val keys = AuthTabResultKeys()
    val older = keys.next("s")
    keys.release()
    val newer = keys.next("s")
    assertNotEquals(older, newer)
    assertFalse(keys.accepts(older))
    assertTrue(keys.accepts(newer))
  }

  @Test
  fun aRecreatedActivityTakesTheResultOfTheKeyItSaved() {
    val keys = AuthTabResultKeys()
    val older = keys.next("a")
    keys.release()
    val newer = keys.next("b")
    val restored = AuthTabResultKeys(keys.sequence, keys.current)
    assertEquals(newer, restored.current)
    assertTrue(restored.accepts(newer))
    assertFalse(restored.accepts(older))
    // Keys handed out after recreation never repeat one from before it.
    restored.release()
    val later = restored.next("a")
    assertNotEquals(older, later)
    assertNotEquals(newer, later)
  }

  @Test
  fun nothingIsTakenAfterTheLaunchSettled() {
    val keys = AuthTabResultKeys()
    val key = keys.next("a")
    keys.release()
    assertFalse(keys.accepts(key))
    assertFalse(AuthTabResultKeys().accepts(key))
  }
}
