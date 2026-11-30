package blog.argosnewdreams.argo

import blog.argosnewdreams.argo.ponte.ContenutoQR
import blog.argosnewdreams.argo.ponte.PinningPonte
import blog.argosnewdreams.argo.ponte.ServerTelefono
import blog.argosnewdreams.argo.ponte.OneDriveTelefono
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

    @Test fun provaInversaComeIlComputer() {
        // hmac.new(b"codice", b"impronta", hashlib.sha256).hexdigest() in ponte_inverso.py
        assertEquals("72d95cab94e650ee28f092cfa6aaa1225b0fa8d807fb07d491424d8b7744b58e", ServerTelefono.hmacHex("codice", "impronta"))
        // hashlib.sha256(segreto).hexdigest(): ciò che il computer conserva (ponte._hash)
        assertEquals("5567ecdea32955e7db7b34381a0fe4c38003bfe44915795c6d67dd5c58d173e1", ServerTelefono.sha256Hex("segreto"))
    }

    @Test fun oneDriveComeIlComputer() {
        // Cifrato da ponte_onedrive.cifra(b"ciao Argo", sha256("segreto"), percorso) su Argo desktop
        val hash = "5567ecdea32955e7db7b34381a0fe4c38003bfe44915795c6d67dd5c58d173e1"
        val percorso = "argo-ponte/tel/incontri/x.argo"
        val dalComputer = "4152474f313556d2ad9021fe5f9e77e8224bb8fd8dbc774227e9f39450220c83e1c56a4b80984cb936fd"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertEquals("ciao Argo", OneDriveTelefono.decifra(dalComputer, hash, percorso).decodeToString())
        val mio = OneDriveTelefono.cifra("riunione".toByteArray(), hash, percorso)
        assertEquals("riunione", OneDriveTelefono.decifra(mio, hash, percorso).decodeToString())
        // Il percorso è autenticato: un file spostato non si apre
        val spostato = runCatching { OneDriveTelefono.decifra(mio, hash, "argo-ponte/tel/incontri/y.argo") }
        org.junit.Assert.assertTrue(spostato.isFailure)
    }

    @Test fun qrConOneDrive() {
        val qr = ContenutoQR.leggi("""argo-ponte:{"v":1,"n":"PC","p":1,"h":[],"f":"x","c":"1","t":"tenant-di-prova","a":"client-di-prova"}""")!!
        assertEquals("tenant-di-prova", qr.tenant)
        assertEquals("client-di-prova", qr.client)
    }
}
