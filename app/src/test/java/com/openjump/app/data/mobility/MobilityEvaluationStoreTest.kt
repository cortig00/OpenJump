package com.openjump.app.data.mobility

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Contrato del almacén de evaluaciones de movilidad sobre un fichero JSON v1 real y temporal.
 *
 * Comprueba persistencia y reapertura, idempotencia, colisión, borrado con dueño exacto, documento
 * corrupto intacto y topes. No hay Android, ni Room, ni backup: el fichero es un temporal de JUnit.
 */
class MobilityEvaluationStoreTest {

    private lateinit var directory: File
    private lateinit var file: File
    private lateinit var store: MobilityEvaluationStore

    private val athlete = MobilityOwner(athleteId = 3L, athleteCreatedAt = 1_600_000_000_000L)
    private val otherAthlete = MobilityOwner(athleteId = 3L, athleteCreatedAt = 1_500_000_000_000L)

    @Before
    fun setUp() {
        directory = Files.createTempDirectory("mobility-store").toFile()
        file = File(directory, "mobility-evaluations-v1.json")
        store = MobilityEvaluationStore(file)
    }

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    private fun canonicalId(seed: String): String = UUID.nameUUIDFromBytes(seed.toByteArray()).toString()

    private fun evaluation(
        seed: String,
        createdAt: Long,
        owner: MobilityOwner = athlete,
        readings: List<MobilityReading> = listOf(
            MobilityReading(MobilityTest.ANKLE_LUNGE, left = 12.5, right = 11.0),
            MobilityReading(MobilityTest.HIP_FLEXION, left = 95.0, right = null),
            MobilityReading(MobilityTest.SHOULDER_FLEXION),
        ),
    ): MobilityEvaluation = MobilityEvaluation(
        id = canonicalId(seed),
        owner = owner,
        createdAt = createdAt,
        readings = readings,
    )

    private fun envelopeJson(evaluations: List<MobilityEvaluation>, version: Int = MOBILITY_FILE_VERSION): String {
        val json = Json {
            encodeDefaults = true
            explicitNulls = true
        }
        return json.encodeToString(
            MobilityEnvelope.serializer(),
            MobilityEnvelope(MOBILITY_FILE_FORMAT, version, evaluations),
        )
    }

    private fun writeDocument(text: String): ByteArray {
        file.writeText(text, Charsets.UTF_8)
        return file.readBytes()
    }

    @Test
    fun `save then reopen returns the owner evaluations latest first`() = runBlocking {
        val older = evaluation(seed = "older", createdAt = 1_000L)
        val newer = evaluation(seed = "newer", createdAt = 2_000L)
        store.save(older)
        store.save(newer)

        val reopened = MobilityEvaluationStore(file)
        val history = reopened.history(athlete)
        assertEquals(listOf(newer.id, older.id), history.map { it.id })
        assertEquals(listOf(newer, older), history)
    }

    @Test
    fun `history never mixes owners with the same athlete id`() = runBlocking {
        val mine = evaluation(seed = "mine", createdAt = 1_000L)
        val theirs = evaluation(seed = "theirs", createdAt = 1_500L, owner = otherAthlete)
        store.save(mine)
        store.save(theirs)

        assertEquals(listOf(mine.id), store.history(athlete).map { it.id })
        assertEquals(listOf(theirs.id), store.history(otherAthlete).map { it.id })
        assertTrue(store.history(MobilityOwner(9L, 1L)).isEmpty())
    }

    @Test
    fun `saving the same id and payload twice is idempotent`() = runBlocking {
        val saved = evaluation(seed = "idempotent", createdAt = 1_000L)
        store.save(saved)
        val firstBytes = file.readBytes()

        store.save(saved)

        assertArrayEquals(firstBytes, file.readBytes())
        assertEquals(1, store.history(athlete).size)
        assertEquals(3, store.history(athlete).single().readings.size)
    }

    @Test
    fun `an id collision with a different payload is rejected and leaves the file untouched`() = runBlocking {
        val saved = evaluation(seed = "collision", createdAt = 1_000L)
        store.save(saved)
        val before = file.readBytes()
        val conflicting = evaluation(
            seed = "collision",
            createdAt = 1_000L,
            readings = listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, left = 20.0)),
        )

        assertThrows(MobilityStoreException::class.java) { runBlocking { store.save(conflicting) } }

        assertArrayEquals(before, file.readBytes())
        assertEquals(listOf(saved), store.history(athlete))
    }

    @Test
    fun `delete only removes an evaluation of the exact owner`() = runBlocking {
        val mine = evaluation(seed = "mine", createdAt = 1_000L)
        store.save(mine)
        val before = file.readBytes()

        assertFalse(store.delete(otherAthlete, mine.id))
        assertArrayEquals(before, file.readBytes())
        assertFalse(store.delete(athlete, canonicalId("absent")))
        assertArrayEquals(before, file.readBytes())

        assertTrue(store.delete(athlete, mine.id))
        assertTrue(store.history(athlete).isEmpty())
        assertFalse(store.delete(athlete, mine.id))
    }

    @Test
    fun `deleteForAthlete removes every evaluation of that athlete and leaves other athletes`() = runBlocking {
        val firstCard = evaluation(seed = "a-first", createdAt = 1_000L)
        // Same numeric athlete id but another card generation: the id alone identifies the athlete.
        val secondCard = evaluation(
            seed = "a-second",
            createdAt = 2_000L,
            owner = MobilityOwner(athleteId = athlete.athleteId, athleteCreatedAt = 1_700_000_000_000L),
        )
        val other = evaluation(
            seed = "b-other",
            createdAt = 1_500L,
            owner = MobilityOwner(athleteId = 42L, athleteCreatedAt = 1_600_000_000_000L),
        )
        store.save(firstCard)
        store.save(secondCard)
        store.save(other)

        assertEquals(2, store.deleteForAthlete(athlete.athleteId))

        assertTrue(store.history(athlete).isEmpty())
        assertTrue(store.history(secondCard.owner).isEmpty())
        assertEquals(listOf(other), store.history(other.owner))
        // Idempotent on a second call: nothing left to remove, no rewrite.
        val after = file.readBytes()
        assertEquals(0, store.deleteForAthlete(athlete.athleteId))
        assertArrayEquals(after, file.readBytes())
    }

    @Test
    fun `deleteForAthlete of an unknown athlete returns zero without rewriting or creating the file`() = runBlocking {
        store.save(evaluation(seed = "keep", createdAt = 1_000L))
        val before = file.readBytes()

        assertEquals(0, store.deleteForAthlete(999L))
        assertArrayEquals(before, file.readBytes())

        assertTrue(file.delete())
        assertEquals(0, store.deleteForAthlete(999L))
        assertFalse(file.exists())
    }

    @Test
    fun `deleteForAthlete leaves a malformed document byte for byte untouched`() = runBlocking {
        val malformed = writeDocument("""{"format":"openjump.mobility","version":1,"evaluations":[ """)

        assertThrows(MobilityStoreException::class.java) { runBlocking { store.deleteForAthlete(3L) } }

        assertArrayEquals(malformed, file.readBytes())
    }

    @Test
    fun `deleteForAthlete rejects a non positive athlete id before touching the file`() = runBlocking {
        store.save(evaluation(seed = "keep", createdAt = 1_000L))
        val before = file.readBytes()

        assertThrows(IllegalArgumentException::class.java) { runBlocking { store.deleteForAthlete(0L) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { store.deleteForAthlete(-8L) } }

        assertArrayEquals(before, file.readBytes())
        assertEquals(1, store.history(athlete).size)
    }

    @Test
    fun `malformed json is reported and left byte for byte untouched`() = runBlocking {
        val malformed = writeDocument("""{"format":"openjump.mobility","version":1,"evaluations":[ """)

        assertThrows(MobilityStoreException::class.java) { runBlocking { store.history(athlete) } }
        assertThrows(MobilityStoreException::class.java) {
            runBlocking { store.save(evaluation(seed = "new", createdAt = 1_000L)) }
        }
        assertThrows(MobilityStoreException::class.java) {
            runBlocking { store.delete(athlete, canonicalId("new")) }
        }
        assertArrayEquals(malformed, file.readBytes())
    }

    @Test
    fun `an unknown envelope version or an unknown key is rejected`() = runBlocking {
        val futureVersion = writeDocument(envelopeJson(emptyList(), version = MOBILITY_FILE_VERSION + 1))
        assertThrows(MobilityStoreException::class.java) { runBlocking { store.history(athlete) } }
        assertArrayEquals(futureVersion, file.readBytes())

        val unknownKey = writeDocument(
            """{"format":"openjump.mobility","version":1,"evaluations":[],"extra":1}""",
        )
        assertThrows(MobilityStoreException::class.java) { runBlocking { store.history(athlete) } }
        assertArrayEquals(unknownKey, file.readBytes())

        val missingVersion = writeDocument("""{"format":"openjump.mobility","evaluations":[]}""")
        assertThrows(MobilityStoreException::class.java) { runBlocking { store.history(athlete) } }
        assertArrayEquals(missingVersion, file.readBytes())
    }

    @Test
    fun `an invalid persisted row is rejected on reload`() = runBlocking {
        val invalid = evaluation(
            seed = "out-of-scale",
            createdAt = 1_000L,
            readings = listOf(MobilityReading(MobilityTest.ANKLE_LUNGE, left = 90.0)),
        )
        val bytes = writeDocument(envelopeJson(listOf(invalid)))

        assertThrows(MobilityStoreException::class.java) { runBlocking { store.history(athlete) } }
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test
    fun `the row cap rejects new saves without evicting stored rows`() = runBlocking {
        val seeded = (0 until MAX_MOBILITY_EVALUATIONS).map { index ->
            evaluation(seed = "seed-$index", createdAt = 1_000L + index)
        }
        val bytes = writeDocument(envelopeJson(seeded))
        assertEquals(MAX_MOBILITY_EVALUATIONS, store.history(athlete).size)

        assertThrows(MobilityStoreException::class.java) {
            runBlocking { store.save(evaluation(seed = "overflow", createdAt = 9_000_000L)) }
        }

        assertArrayEquals(bytes, file.readBytes())
        assertEquals(MAX_MOBILITY_EVALUATIONS, store.history(athlete).size)
    }

    @Test
    fun `an oversized document is rejected before decoding`() = runBlocking {
        val header = """{"format":"openjump.mobility","version":1,"evaluations":[]}"""
        val padding = " ".repeat((MAX_MOBILITY_FILE_BYTES - header.length + 1).toInt())
        val bytes = writeDocument(header + padding)

        assertThrows(MobilityStoreException::class.java) { runBlocking { store.history(athlete) } }
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test
    fun `reads and rejected deletes never create the file`() = runBlocking {
        assertFalse(file.exists())
        assertTrue(store.history(athlete).isEmpty())
        assertFalse(store.delete(athlete, canonicalId("absent")))
        assertFalse(file.exists())
    }

    @Test
    fun `a save leaves no temporary files behind`() = runBlocking {
        store.save(evaluation(seed = "temporary", createdAt = 1_000L))
        val leftovers = directory.listFiles().orEmpty().filter { it.name != file.name }
        assertTrue(leftovers.map { it.name }.toString(), leftovers.isEmpty())
    }

    @Test
    fun `the stored document is the v1 envelope with canonical order`() = runBlocking {
        store.save(evaluation(seed = "first", createdAt = 1_000L))
        store.save(evaluation(seed = "second", createdAt = 2_000L))
        val text = String(file.readBytes(), StandardCharsets.UTF_8)

        assertTrue(text.contains("\"format\":\"$MOBILITY_FILE_FORMAT\""))
        assertTrue(text.contains("\"version\":$MOBILITY_FILE_VERSION"))
        assertTrue(text.indexOf(canonicalId("second")) < text.indexOf(canonicalId("first")))
    }
}
