package br.com.m1000.observacoes

import br.com.m1000.observacoes.dominio.NovaObservacao
import br.com.m1000.observacoes.dominio.ObservacaoResposta
import br.com.m1000.observacoes.dominio.ResumoGeral
import br.com.m1000.observacoes.dominio.TipoAlvo
import br.com.m1000.observacoes.dominio.parseDataHora
import br.com.m1000.observacoes.dominio.paraObservacao
import br.com.m1000.observacoes.dominio.resumoDoInstrumento
import br.com.m1000.observacoes.dominio.resumoGeral
import br.com.m1000.observacoes.dominio.validar
import br.com.m1000.observacoes.persistencia.RepositorioObservacoes
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.nio.file.Path

@Serializable
data class ErroResposta(val erro: String)

@Serializable
data class SaudeResposta(val status: String, val servico: String)

fun main() {
    val porta = (System.getenv("PORT") ?: "8080").toIntOrNull() ?: 8080
    embeddedServer(Netty, port = porta, host = "0.0.0.0") {
        module()
    }.start(wait = true)
}

/** Modulo padrao: le o caminho do arquivo de dados da env DADOS_JSON (padrao dados.json). */
fun Application.module() {
    val caminho = Path.of(System.getenv("DADOS_JSON")?.takeIf { it.isNotBlank() } ?: "dados.json")
    module(RepositorioObservacoes(caminho))
}

/** Modulo injetavel (usado nos testes com arquivo temporario). */
fun Application.module(repositorio: RepositorioObservacoes) {
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true // aceita (e ignora) "qualidade" vinda no POST
                encodeDefaults = true
            }
        )
    }

    install(StatusPages) {
        exception<IllegalArgumentException> { call, erro ->
            call.respond(HttpStatusCode.BadRequest, ErroResposta(erro.message ?: "requisição inválida"))
        }
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErroResposta("corpo da requisição inválido (JSON esperado)"))
        }
        exception<SerializationException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErroResposta("corpo da requisição inválido (JSON esperado)"))
        }
        exception<Throwable> { call, erro ->
            println("erro interno: ${erro.javaClass.simpleName}: ${erro.message}")
            call.respond(HttpStatusCode.InternalServerError, ErroResposta("erro interno do servidor"))
        }
    }

    routing {
        get("/saude") {
            call.respond(SaudeResposta(status = "ok", servico = "diario-de-observacoes-astronomicas"))
        }

        post("/observacoes") {
            val entrada = call.receive<NovaObservacao>()
            val observacao = validar(entrada).paraObservacao()
            repositorio.adicionar(observacao)
            call.respond(HttpStatusCode.Created, ObservacaoResposta.de(observacao))
        }

        get("/observacoes") {
            val tipoAlvo = call.queryParameters["tipoAlvo"]?.trim()?.takeIf { it.isNotBlank() }
            if (tipoAlvo != null && TipoAlvo.fromValor(tipoAlvo) == null) {
                throw IllegalArgumentException(
                    "tipoAlvo inválido: '$tipoAlvo'. Valores aceitos: ${TipoAlvo.valores().joinToString(", ")}"
                )
            }
            val instrumento = call.queryParameters["instrumento"]?.trim()?.takeIf { it.isNotBlank() }
            val deTxt = call.queryParameters["de"]?.trim()?.takeIf { it.isNotBlank() }
            val ateTxt = call.queryParameters["ate"]?.trim()?.takeIf { it.isNotBlank() }
            // Parse ja valida o formato (400 via StatusPages se invalido).
            val de = deTxt?.let { parseDataHora(it) }
            val ate = ateTxt?.let { parseDataHora(it) }

            val filtradas = repositorio.listar().filter { obs ->
                (tipoAlvo == null || obs.tipoAlvo == tipoAlvo) &&
                    (instrumento == null || obs.instrumento.contains(instrumento, ignoreCase = true)) &&
                    (de == null || !parseDataHora(obs.dataHora).isBefore(de)) &&
                    (ate == null || !parseDataHora(obs.dataHora).isAfter(ate))
            }
            call.respond(filtradas.map { ObservacaoResposta.de(it) })
        }

        get("/observacoes/{id}") {
            val id = call.parameters["id"].orEmpty()
            val observacao = repositorio.buscarPorId(id)
            if (observacao == null) {
                call.respond(HttpStatusCode.NotFound, ErroResposta("observação não encontrada: $id"))
            } else {
                call.respond(ObservacaoResposta.de(observacao))
            }
        }

        get("/instrumentos/{nome}/resumo") {
            val nome = call.parameters["nome"].orEmpty()
            val resumo = resumoDoInstrumento(repositorio.listar(), nome)
            if (resumo == null) {
                call.respond(HttpStatusCode.NotFound, ErroResposta("instrumento não encontrado: $nome"))
            } else {
                call.respond(resumo)
            }
        }

        get("/resumo") {
            val resumo: ResumoGeral = resumoGeral(repositorio.listar())
            call.respond(resumo)
        }
    }
}
