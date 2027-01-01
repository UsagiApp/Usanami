package org.draken.usanami.player.skip

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AniskipApiTest {

	@Test
	fun opAndEdParseToMilliseconds() {
		val json = JSONObject(
			"""
			{
			  "found": true,
			  "statusCode": 200,
			  "results": [
			    {
			      "interval": { "startTime": 12.5, "endTime": 102.25 },
			      "skipType": "op",
			      "skipId": "op-1",
			      "episodeLength": 1420
			    },
			    {
			      "interval": { "startTime": 1343.0, "endTime": 1420.0 },
			      "skipType": "ed",
			      "skipId": "ed-1",
			      "episodeLength": 1420
			    }
			  ]
			}
			""".trimIndent(),
		)

		val result = parseSkipTimes(json)

		assertEquals(2, result.size)
		assertEquals(SkipInterval(12500L, 102250L, SkipType.INTRO), result[0])
		assertEquals(SkipInterval(1343000L, 1420000L, SkipType.OUTRO), result[1])
		assertTrue(result[0].contains(60000L))
		assertFalse(result[0].contains(102250L))
	}

	@Test
	fun notFoundYieldsEmpty() {
		val json = JSONObject("""{"found":false,"statusCode":404,"message":"No skip times found"}""")

		assertTrue(parseSkipTimes(json).isEmpty())
	}

	@Test
	fun mixedAndRecapMapToIntroOutro() {
		val json = JSONObject(
			"""
			{
			  "found": true,
			  "results": [
			    { "interval": { "startTime": 5.0, "endTime": 20.0 }, "skipType": "recap" },
			    { "interval": { "startTime": 60.0, "endTime": 150.0 }, "skipType": "mixed-op" },
			    { "interval": { "startTime": 1200.0, "endTime": 1300.0 }, "skipType": "mixed-ed" }
			  ]
			}
			""".trimIndent(),
		)

		val result = parseSkipTimes(json)

		assertEquals(3, result.size)
		assertEquals(SkipType.INTRO, result[0].type)
		assertEquals(SkipType.INTRO, result[1].type)
		assertEquals(SkipType.OUTRO, result[2].type)
	}

	@Test
	fun malformedIntervalsAreDropped() {
		val json = JSONObject(
			"""
			{
			  "found": true,
			  "results": [
			    { "interval": { "startTime": 30.0, "endTime": 10.0 }, "skipType": "op" },
			    { "interval": { "startTime": 5.0, "endTime": 20.0 }, "skipType": "unknown" },
			    { "skipType": "op" },
			    { "interval": { "startTime": 40.0, "endTime": 80.0 }, "skipType": "op" }
			  ]
			}
			""".trimIndent(),
		)

		val result = parseSkipTimes(json)

		assertEquals(1, result.size)
		assertEquals(SkipInterval(40000L, 80000L, SkipType.INTRO), result[0])
	}
}
