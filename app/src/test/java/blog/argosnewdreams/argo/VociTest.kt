package blog.argosnewdreams.argo

import blog.argosnewdreams.argo.modello.Segmento
import blog.argosnewdreams.argo.voci.DivisoreVoci
import blog.argosnewdreams.argo.voci.RiconoscitoreVoce
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class VociTest {

    @Test fun abbinamentoUnoAUno() {
        val impronte = mapOf("P1" to floatArrayOf(1f, 0f), "P2" to floatArrayOf(0.9f, 0.1f), "P3" to floatArrayOf(0f, 1f))
        val candidati = listOf("Anna" to floatArrayOf(1f, 0f), "Bruno" to floatArrayOf(-1f, 0f))
        // Anna va al più simile (P1); P2 somiglia ad Anna ma Anna è già presa; Bruno sotto soglia per tutti
        assertEquals(mapOf("P1" to "Anna"), RiconoscitoreVoce.abbina(impronte, candidati, 0.5f))
    }

    @Test fun assegnaPerSovrapposizioneOVicinanza() {
        val turni = listOf(DivisoreVoci.Turno("P1", 0.0, 5.0), DivisoreVoci.Turno("P2", 5.0, 10.0))
        val segmenti = listOf(Segmento(0.5, 4.0, "a"), Segmento(4.5, 9.0, "b"), Segmento(20.0, 21.0, "c"))
        assertEquals(listOf("P1", "P2", "P2"), DivisoreVoci.assegna(turni, segmenti).map { it.parlante })
    }

    @Test fun leggeIlWavDiArgo() {
        val f = File.createTempFile("prova", ".wav")
        blog.argosnewdreams.argo.audio.FileWav(f).use { it.scrivi(byteArrayOf(0, 0x40, 0, -0x40)) }
        val campioni = DivisoreVoci.leggiWav(f)
        assertEquals(2, campioni.size)
        assertEquals(0.5f, campioni[0], 1e-4f)
        assertEquals(-0.5f, campioni[1], 1e-4f)
        f.delete()
    }
}
