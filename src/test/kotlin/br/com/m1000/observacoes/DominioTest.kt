package br.com.m1000.observacoes

import br.com.m1000.observacoes.dominio.NovaObservacao
import br.com.m1000.observacoes.dominio.classificarQualidade
import br.com.m1000.observacoes.dominio.mediaMagnitudeLimite
import br.com.m1000.observacoes.dominio.melhoresObservacoes
import br.com.m1000.observacoes.dominio.notaQualidade
import br.com.m1000.observacoes.dominio.paraObservacao
import br.com.m1000.observacoes.dominio.resumoDoInstrumento
import br.com.m1000.observacoes.dominio.resumoGeral
import br.com.m1000.observacoes.dominio.resumoPorTipo
import br.com.m1000.observacoes.dominio.validar
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DominioTest {

    private fun nova(
        alvo: String = "Júpiter",
        tipoAlvo: String = "planeta",
        instrumento: String = "Telescópio 70mm",
        magnitudeLimite: Double = 5.5,
        seeing: Int = 4,
        dataHora: String = "2026-01-15T21:30:00-03:00",
        notas: String? = "Banda GRS visível",
    ) = NovaObservacao(alvo, tipoAlvo, instrumento, magnitudeLimite, seeing, dataHora, notas)

    private fun obs(id: String, alvo: String, tipo: String, instrumento: String, mag: Double, seeing: Int, data: String) =
        validar(nova(alvo = alvo, tipoAlvo = tipo, instrumento = instrumento, magnitudeLimite = mag, seeing = seeing, dataHora = data))
            .paraObservacao(id)

    // ---------- validar ----------

    @Test
    fun `validar aceita observacao valida e normaliza espacos e notas em branco`() {
        val ok = validar(nova(alvo = "  Júpiter  ", instrumento = " Telescópio 70mm ", notas = "  "))
        assertEquals("Júpiter", ok.alvo)
        assertEquals("Telescópio 70mm", ok.instrumento)
        assertNull(ok.notas)
    }

    @Test
    fun `validar rejeita alvo em branco`() {
        val erro = assertThrows(IllegalArgumentException::class.java) { validar(nova(alvo = " ")) }
        assertTrue(erro.message!!.contains("alvo"))
    }

    @Test
    fun `validar rejeita instrumento em branco`() {
        val erro = assertThrows(IllegalArgumentException::class.java) { validar(nova(instrumento = "")) }
        assertTrue(erro.message!!.contains("instrumento"))
    }

    @Test
    fun `validar rejeita tipoAlvo fora da lista`() {
        val erro = assertThrows(IllegalArgumentException::class.java) { validar(nova(tipoAlvo = "galaxia")) }
        assertTrue(erro.message!!.contains("tipoAlvo"))
        // todos os valores aceitos passam
        listOf("planeta", "estrela", "nebulosa", "cometa", "chuvaDeMeteoros", "lua").forEach {
            validar(nova(tipoAlvo = it))
        }
    }

    @Test
    fun `validar rejeita seeing fora de 1 a 5`() {
        assertThrows(IllegalArgumentException::class.java) { validar(nova(seeing = 0)) }
        assertThrows(IllegalArgumentException::class.java) { validar(nova(seeing = 6)) }
        validar(nova(seeing = 1)); validar(nova(seeing = 5))
    }

    @Test
    fun `validar rejeita magnitudeLimite fora de 0 a 12`() {
        assertThrows(IllegalArgumentException::class.java) { validar(nova(magnitudeLimite = -0.5)) }
        assertThrows(IllegalArgumentException::class.java) { validar(nova(magnitudeLimite = 12.5)) }
        validar(nova(magnitudeLimite = 0.0)); validar(nova(magnitudeLimite = 12.0))
    }

    @Test
    fun `validar rejeita dataHora nao ISO`() {
        val erro = assertThrows(IllegalArgumentException::class.java) { validar(nova(dataHora = "15/01/2026")) }
        assertTrue(erro.message!!.contains("dataHora"))
    }

    // ---------- classificarQualidade: todas as faixas da tabela ----------

    @Test
    fun `classificar excelente exige seeing alto e magnitude alta`() {
        assertEquals("excelente", classificarQualidade(seeing = 4, magnitudeLimite = 5.5))
        assertEquals("excelente", classificarQualidade(seeing = 5, magnitudeLimite = 6.2))
    }

    @Test
    fun `classificar boa com seeing razoavel e magnitude media-alta`() {
        assertEquals("boa", classificarQualidade(seeing = 3, magnitudeLimite = 5.0))
        assertEquals("boa", classificarQualidade(seeing = 5, magnitudeLimite = 4.5))
        assertEquals("boa", classificarQualidade(seeing = 4, magnitudeLimite = 5.4))
    }

    @Test
    fun `classificar regular com seeing bom mas ceu limitado`() {
        assertEquals("regular", classificarQualidade(seeing = 3, magnitudeLimite = 4.0))
        assertEquals("regular", classificarQualidade(seeing = 5, magnitudeLimite = 3.0))
    }

    @Test
    fun `classificar ruim quando seeing e baixo mesmo com magnitude alta`() {
        assertEquals("ruim", classificarQualidade(seeing = 1, magnitudeLimite = 7.0))
        assertEquals("ruim", classificarQualidade(seeing = 2, magnitudeLimite = 6.0))
    }

    @Test
    fun `classificar ruim quando magnitudeLimite e baixa demais`() {
        assertEquals("ruim", classificarQualidade(seeing = 5, magnitudeLimite = 2.0))
        assertEquals("ruim", classificarQualidade(seeing = 3, magnitudeLimite = 2.9))
    }

    @Test
    fun `nota de qualidade ordena melhores noites`() {
        assertEquals(62.0, notaQualidade(seeing = 5, magnitudeLimite = 12.0))
        assertTrue(notaQualidade(5, 6.0) > notaQualidade(4, 6.0))
        assertTrue(notaQualidade(4, 6.0) > notaQualidade(4, 5.0))
    }

    // ---------- resumos ----------

    private fun diario() = listOf(
        obs("1", "Júpiter", "planeta", "Telescópio 70mm", 6.0, 5, "2026-01-15T21:30:00-03:00"),
        obs("2", "Nebulosa de Órion", "nebulosa", "Telescópio 70mm", 5.0, 3, "2026-01-16T22:00:00-03:00"),
        obs("3", "Lua crescente", "lua", "Binóculo 10x50", 7.0, 1, "2026-01-20T20:00:00-03:00"),
    )

    @Test
    fun `resumoPorTipo conta cada tipo e mantem zeros`() {
        val resumo = resumoPorTipo(diario())
        assertEquals(1, resumo["planeta"])
        assertEquals(1, resumo["nebulosa"])
        assertEquals(1, resumo["lua"])
        assertEquals(0, resumo["cometa"])
        assertEquals(6, resumo.size)
    }

    @Test
    fun `mediaMagnitudeLimite e zero sem observacoes`() {
        assertEquals(0.0, mediaMagnitudeLimite(emptyList()))
        assertEquals(6.0, mediaMagnitudeLimite(diario())) // (6+5+7)/3
    }

    @Test
    fun `melhores observacoes ordenam pela nota`() {
        val melhores = melhoresObservacoes(diario())
        assertEquals(listOf("1", "2", "3"), melhores.map { it.id }) // notas 56, 35, 17
    }

    @Test
    fun `resumoDoInstrumento agrega e ignora caixa`() {
        val resumo = resumoDoInstrumento(diario(), "telescópio 70mm")!!
        assertEquals("Telescópio 70mm", resumo.instrumento)
        assertEquals(2, resumo.total)
        assertEquals(5.5, resumo.mediaMagnitudeLimite)
        assertEquals(4.0, resumo.mediaSeeing)
        assertEquals("excelente", resumo.melhorQualidade)
        assertEquals("Júpiter", resumo.melhorAlvo)
    }

    @Test
    fun `resumoDoInstrumento retorna null para instrumento desconhecido`() {
        assertNull(resumoDoInstrumento(diario(), "Telescópio Newton 200mm"))
    }

    @Test
    fun `resumoGeral vazio e preenchido`() {
        val vazio = resumoGeral(emptyList())
        assertEquals(0, vazio.total)
        assertEquals(0.0, vazio.mediaMagnitudeLimite)
        assertNull(vazio.melhorQualidade)
        assertTrue(vazio.melhoresObservacoes.isEmpty())

        val geral = resumoGeral(diario())
        assertEquals(3, geral.total)
        assertEquals(6.0, geral.mediaMagnitudeLimite)
        assertEquals("excelente", geral.melhorQualidade) // melhor noite (Júpiter)
        assertEquals("Júpiter", geral.melhorAlvo)
        assertEquals(2, geral.porInstrumento["Telescópio 70mm"])
        assertEquals("Júpiter", geral.melhoresObservacoes.first().alvo)
    }
}
