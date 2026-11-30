package blog.argosnewdreams.argo

import blog.argosnewdreams.argo.ponte.ContenutoQR
import blog.argosnewdreams.argo.ponte.PinningPonte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Il QR è lo stesso che Argo sul computer mostra all'iPhone: il formato deve restare compatibile. */
class PonteTest {

    private val esempio =
        """argo-ponte:{"v":1,"n":"Mac di prova","p":47321,"h":["192.168.1.10","10.0.0.5"],"f":"AbC-_dEf","c":"123456","i":"id-1"}"""

    @Test fun leggeIlQrDiArgo() {
        val qr = ContenutoQR.leggi(esempio)!!
        assertEquals("Mac di prova", qr.nome)
        assertEquals(47321, qr.porta)
        assertEquals(listOf("192.168.1.10", "10.0.0.5"), qr.indirizzi)
        assertEquals("AbC-_dEf", qr.impronta)
        assertEquals("123456", qr.codice)
        assertEquals("id-1", qr.id)
    }

    @Test fun idFacoltativo() {
        val qr = ContenutoQR.leggi("""argo-ponte:{"v":1,"n":"PC","p":1,"h":[],"f":"x","c":"1"}""")!!
        assertNull(qr.id)
    }

    @Test fun rifiutaQrEstranei() {
        assertNull(ContenutoQR.leggi("https://esempio.it"))
        assertNull(ContenutoQR.leggi("argo-ponte:non json"))
        assertNull(ContenutoQR.leggi("""argo-ponte:{"v":2,"n":"PC","p":1,"h":[],"f":"x","c":"1"}"""))
        assertNull(ContenutoQR.leggi("""argo-ponte:{"v":1,"n":"PC"}"""))
    }

    @Test fun improntaComeIlComputer() {
        // SHA-256 di "abc" in base64url senza «=», come base64.urlsafe_b64encode(...).rstrip("=") in ponte.py
        assertEquals("ungWv48Bz-pBQUDeXa4iI7ADYaOWF3qctBD_YfIAFa0", PinningPonte.impronta("abc".toByteArray()))
    }
}
