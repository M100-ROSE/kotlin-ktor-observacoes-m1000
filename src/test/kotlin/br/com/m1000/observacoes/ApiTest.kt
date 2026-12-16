package br.com.m1000.observacoes

import br.com.m1000.observacoes.dominio.NovaObservacao
import br.com.m1000.observacoes.dominio.ObservacaoResposta
import br.com.m1000.observacoes.dominio.ResumoGeral
import br.com.m1000.observacoes.dominio.ResumoInstrumento
import br.com.m1000.observacoes.dominio.paraObservacao
import br.com.m1000.observacoes.dominio.validar
import br.com.m1000.observacoes.persistencia.RepositorioObservacoes
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class ApiTest {

    @TempDir
    lateinit var pasta: Path

    private val jsonResp = Json { ignoreUnknownKeys = true }

    private suspend inline fun <reified T> HttpResponse.ler(): T =
        jsonResp.decodeFromString(serializer<T>(), bodyAsText())

    private fun repositorio() = RepositorioObservacoes(pasta.resolve("dados-teste.json"))

    private fun semear(repo: RepositorioObservacoes) {
        repo.adicionar(
            validar(NovaObservacao("Júpiter", "planeta", "Telescópio 70mm", 6.0, 5, "2026-01-15T21:30:00-03:00"))
                .paraObservacao("11111111-1111-1111-1111-111111111111")
        )
        repo.adicionar(
            validar(
                NovaObservacao(
                    "Lua crescente", "lua", "Binóculo 10x50", 7.0, 1,
                    "2026-01-20T20:00:00-03:00", "Turbulência forte"
                )
            ).paraObservacao("22222222-2222-2222-2222-222222222222")
        )
    }

    private fun corpoPost(alvo: String, tipo: String, instrumento: String, mag: Double, seeing: Int, data: String) =
        """{"alvo":"$alvo","tipoAlvo":"$tipo","instrumento":"$instrumento","magnitudeLimite":$mag,"seeing":$seeing,"dataHora":"$data"}"""

    @Test
    fun `GET saude responde ok`() = testApplication {
        application { module(repositorio()) }
        val resposta = client.get("/saude")
        assertEquals(HttpStatusCode.OK, resposta.status)
        assertTrue(resposta.bodyAsText().contains("diario-de-observacoes"))
    }

    @Test
    fun `POST valido retorna 201 com qualidade calculada e persiste`() = testApplication {
        val repo = repositorio()
        application { module(repo) }
        val resposta = client.post("/observacoes") {
            contentType(ContentType.Application.Json)
            setBody(corpoPost("Júpiter", "planeta", "Telescópio 70mm", 6.0, 5, "2026-01-15T21:30:00-03:00"))
        }
        assertEquals(HttpStatusCode.Created, resposta.status)
        val criada: ObservacaoResposta = resposta.ler()
        assertNotNull(criada.id)
        assertEquals("excelente", criada.qualidade) // seeing 5 + magLim 6.0
        assertEquals(56.0, criada.notaQualidade)
        assertEquals(1, repo.listar().size)
    }

    @Test
    fun `POST com qualidade na entrada ignora o campo e recalcula`() = testApplication {
        application { module(repositorio()) }
        val resposta = client.post("/observacoes") {
            contentType(ContentType.Application.Json)
            setBody(
                """{"alvo":"Lua","tipoAlvo":"lua","instrumento":"Olho nu","magnitudeLimite":2.0,"seeing":5,"dataHora":"2026-02-01T20:00:00-03:00","qualidade":"excelente"}"""
            )
        }
        assertEquals(HttpStatusCode.Created, resposta.status)
        // seeing=5 mas magLim=2.0 => ruim (a qualidade enviada nao vale)
        assertTrue(resposta.bodyAsText().contains("\"ruim\""))
    }

    @Test
    fun `POST invalido retorna 400 com erro`() = testApplication {
        application { module(repositorio()) }
        suspend fun post(corpo: String) = client.post("/observacoes") {
            contentType(ContentType.Application.Json)
            setBody(corpo)
        }

        // seeing fora de 1..5
        val r1 = post(corpoPost("Marte", "planeta", "Binóculo", 5.0, 9, "2026-01-15T21:30:00-03:00"))
        assertEquals(HttpStatusCode.BadRequest, r1.status)
        val erro1: ErroResposta = r1.ler()
        assertTrue(erro1.erro.contains("seeing"))

        // alvo em branco
        val r2 = post(corpoPost(" ", "planeta", "Binóculo", 5.0, 3, "2026-01-15T21:30:00-03:00"))
        assertEquals(HttpStatusCode.BadRequest, r2.status)

        // tipoAlvo invalido
        val r3 = post(corpoPost("Céu", "galaxia", "Binóculo", 5.0, 3, "2026-01-15T21:30:00-03:00"))
        assertEquals(HttpStatusCode.BadRequest, r3.status)
        assertTrue(r3.ler<ErroResposta>().erro.contains("tipoAlvo"))
    }

    @Test
    fun `POST com JSON malformado retorna 400`() = testApplication {
        application { module(repositorio()) }
        val resposta = client.post("/observacoes") {
            contentType(ContentType.Application.Json)
            setBody("{isto nao e json")
        }
        assertEquals(HttpStatusCode.BadRequest, resposta.status)
        assertTrue(resposta.bodyAsText().contains("erro"))
    }

    @Test
    fun `GET observacoes lista com qualidade derivada`() = testApplication {
        val repo = repositorio().also { semear(it) }
        application { module(repo) }
        val lista: List<ObservacaoResposta> = client.get("/observacoes").ler()
        assertEquals(2, lista.size)
        assertTrue(lista.any { it.qualidade == "excelente" })
        assertTrue(lista.any { it.qualidade == "ruim" }) // Lua: seeing 1
    }

    @Test
    fun `GET observacoes filtra por tipoAlvo instrumento e periodo`() = testApplication {
        val repo = repositorio().also { semear(it) }
        application { module(repo) }
        val porTipo: List<ObservacaoResposta> = client.get("/observacoes?tipoAlvo=planeta").ler()
        assertEquals(1, porTipo.size)
        assertEquals("Júpiter", porTipo.first().alvo)

        val porInstrumento: List<ObservacaoResposta> = client.get("/observacoes?instrumento=bin%C3%B3culo").ler()
        assertEquals(1, porInstrumento.size)
        assertEquals("lua", porInstrumento.first().tipoAlvo)

        val noPeriodo: List<ObservacaoResposta> =
            client.get("/observacoes?de=2026-01-18T00:00:00-03:00&ate=2026-01-31T23:59:59-03:00").ler()
        assertEquals(1, noPeriodo.size)
        assertEquals("Lua crescente", noPeriodo.first().alvo)
    }

    @Test
    fun `GET observacoes com tipoAlvo invalido retorna 400`() = testApplication {
        application { module(repositorio()) }
        val resposta = client.get("/observacoes?tipoAlvo=galaxia")
        assertEquals(HttpStatusCode.BadRequest, resposta.status)
    }

    @Test
    fun `GET observacao por id retorna detalhe e 404 para inexistente`() = testApplication {
        val repo = repositorio().also { semear(it) }
        application { module(repo) }
        val detalhe: ObservacaoResposta = client.get("/observacoes/11111111-1111-1111-1111-111111111111").ler()
        assertEquals("Júpiter", detalhe.alvo)
        assertEquals("excelente", detalhe.qualidade)

        val naoAchou = client.get("/observacoes/nao-existe")
        assertEquals(HttpStatusCode.NotFound, naoAchou.status)
        assertTrue(naoAchou.ler<ErroResposta>().erro.contains("não encontrada"))
    }

    @Test
    fun `GET resumo de instrumento retorna agregados e 404 para desconhecido`() = testApplication {
        val repo = repositorio().also { semear(it) }
        application { module(repo) }
        val resumo: ResumoInstrumento = client.get("/instrumentos/Telesc%C3%B3pio%2070mm/resumo").ler()
        assertEquals(1, resumo.total)
        assertEquals(6.0, resumo.mediaMagnitudeLimite)
        assertEquals("excelente", resumo.melhorQualidade)
        assertEquals(1, resumo.porTipo["planeta"])

        val naoAchou = client.get("/instrumentos/NaoExiste/resumo")
        assertEquals(HttpStatusCode.NotFound, naoAchou.status)
        assertTrue(naoAchou.ler<ErroResposta>().erro.contains("instrumento não encontrado"))
    }

    @Test
    fun `GET resumo geral com e sem observacoes`() = testApplication {
        val repo = repositorio()
        application { module(repo) }
        val vazio: ResumoGeral = client.get("/resumo").ler()
        assertEquals(0, vazio.total)
        assertEquals(0.0, vazio.mediaMagnitudeLimite)
        assertEquals(null, vazio.melhorQualidade)

        semear(repo)
        val geral: ResumoGeral = client.get("/resumo").ler()
        assertEquals(2, geral.total)
        assertEquals(6.5, geral.mediaMagnitudeLimite) // (6.0 + 7.0) / 2
        assertEquals(1, geral.porTipo["planeta"])
        assertEquals(1, geral.porInstrumento["Telescópio 70mm"])
        assertEquals("excelente", geral.melhorQualidade)
        assertEquals("Júpiter", geral.melhorAlvo)
        assertEquals("Júpiter", geral.melhoresObservacoes.first().alvo)
    }
}
