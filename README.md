# Diário de Observações Astronômicas — Kotlin + Ktor

API REST em **Kotlin + Ktor** que é o diário de bordo (*logbook*) manual de quem
observa o céu: cada registro guarda o alvo observado (Júpiter, Nebulosa de Órion,
a Lua…), o instrumento usado, a magnitude limite e o *seeing* da sessão, e a API
**classifica a qualidade da noite** combinando esses dois últimos valores.

Não há sensores nem automação: é um registro manual, feito pelo observador depois
da sessão, como um caderno de observações — só que consultável por filtros e com
resumos automáticos por instrumento e por tipo de alvo.

## Stack

| Peça | Versão |
|---|---|
| Kotlin (JVM + plugin de serialização) | 2.4.21 |
| Ktor (Netty, Content Negotiation, Status Pages, kotlinx-json) | 3.6.2 |
| kotlinx-serialization-json | 1.11.0 |
| Gradle (wrapper) | 9.9.4 |
| Bytecode alvo | JVM 17 |
| JDK local para rodar | 26 (`C:\Program Files\jdk-26.0.1`) |
| Testes | JUnit 5.14.5 + Ktor `testApplication` |

### Nota sobre as versões (desvio documentado)

Esta é a combinação já validada neste ambiente. O par antigo
**Gradle 8.10.2 + Kotlin 2.0 quebra no JDK 26** (o Gradle antigo não reconhece/
não roda nesse JDK), por isso o projeto usa **Gradle 9.9.4 + Kotlin 2.4.21**,
mantendo o *bytecode* alvo em **JVM 17** (`jvmTarget`/`targetCompatibility`).
Não usamos `jvmToolchain(17)` de propósito: ele exigiria um JDK 17 instalado ou
provisionado, quando aqui só há o JDK 26 — compilar com alvo 17 rodando no 26
entrega o mesmo artefato sem essa exigência.

## Como rodar

Pré-requisito: JDK instalado e `JAVA_HOME` apontando para ele (nesta máquina,
`C:\Program Files\jdk-26.0.1`). O wrapper baixa/usa o Gradle 9.9.4 sozinho.

```powershell
# testes (o build completo, do zero)
.\gradlew.bat clean test

# subir o servidor (porta padrão 8080)
.\gradlew.bat run
```

Variáveis de ambiente:

| Variável | Padrão | Efeito |
|---|---|---|
| `PORT` | `8080` | porta do servidor |
| `DADOS_JSON` | `dados.json` | arquivo JSON de persistência |

Exemplo (PowerShell):

```powershell
$env:PORT = "18080"
$env:DADOS_JSON = "dados.json"
.\gradlew.bat run
```

> Observação de Windows/PowerShell: o `curl.exe` nativo sofre com as aspas do
> JSON inline no PowerShell. Para o POST de teste abaixo, prefira gravar o corpo
> num arquivo `corpo.json` e usar `--data-binary "@corpo.json"` (foi assim que as
> saídas reais deste README foram capturadas) — ou use Git Bash/`curl` do MSYS.

## Domínio

### Observação

| Campo | Tipo | Regra |
|---|---|---|
| `id` | string (UUID) | gerado pelo servidor |
| `alvo` | string | obrigatório (ex.: `"Júpiter"`, `"Nebulosa de Órion"`) |
| `tipoAlvo` | string | um de `planeta`, `estrela`, `nebulosa`, `cometa`, `chuvaDeMeteoros`, `lua` |
| `instrumento` | string | obrigatório (ex.: `"Telescópio 70mm"`) |
| `magnitudeLimite` | number | entre `0` e `12` — maior = céu melhor/mais escuro |
| `seeing` | inteiro | entre `1` e `5` — `5` = atmosfera calma, imagem estável |
| `dataHora` | string ISO-8601 | ex.: `"2026-01-15T21:30:00-03:00"` (aceita offset, `Z` ou local) |
| `notas` | string ou `null` | opcional; texto em branco é normalizado para `null` |

### Classificação de qualidade (derivada, nunca persistida)

A `qualidade` é **calculada** de `seeing` + `magnitudeLimite` a cada leitura —
não é gravada no `dados.json` e é ignorada se vier no POST. As regras são
aplicadas **em ordem** (a primeira que casa vence), exatamente como em
`dominio/Observacao.kt`:

| # | Condição | Qualidade | Por quê |
|---|---|---|---|
| 1 | `seeing <= 2` | `ruim` | atmosfera turbulenta: magLim alta não salva a sessão |
| 2 | `seeing >= 4` **e** `magnitudeLimite >= 5.5` | `excelente` | ar calmo + céu escuro |
| 3 | `seeing >= 3` **e** `magnitudeLimite >= 4.5` | `boa` | bom ar e céu razoável |
| 4 | `seeing >= 3` **e** `magnitudeLimite >= 3.0` | `regular` | observável, com limitações |
| 5 | qualquer outro caso | `ruim` | céu claro demais (`magnitudeLimite < 3.0`) |

Exemplos: `seeing=5, magLim=6.0 → excelente` · `seeing=3, magLim=5.0 → boa` ·
`seeing=4, magLim=4.0 → regular` · `seeing=1, magLim=7.0 → ruim` (o seeing manda) ·
`seeing=5, magLim=2.0 → ruim` (magLim baixa demais, mesmo com ar calmo).

Para ranquear as "melhores noites" usa-se uma nota numérica simples, também derivada:

```
notaQualidade = seeing * 10 + magnitudeLimite      (faixa possível: 10.0 a 62.0)
```

O seeing pesa mais que a magnitude porque atmosfera calma é o fator que o
observador não controla e o que mais arruina uma sessão.

### Validação (tudo no domínio puro, mensagens em pt-BR)

`alvo` e `instrumento` obrigatórios · `tipoAlvo` na enum · `seeing` em `1..5` ·
`magnitudeLimite` em `0..12` · `dataHora` ISO-8601 parseável. Violações viram
`400 {"erro": "..."}` via Status Pages.

## Endpoints

| Método e rota | Descrição | Respostas |
|---|---|---|
| `GET /saude` | health check | `200 {"status":"ok","servico":"diario-de-observacoes-astronomicas"}` |
| `POST /observacoes` | cria observação | `201` com a observação + `qualidade`/`notaQualidade`; `400` se inválida |
| `GET /observacoes` | lista (com qualidade derivada) | filtros `?tipoAlvo=`, `?instrumento=` (contém, ignora caixa), `?de=&ate=` (ISO-8601, inclusive) |
| `GET /observacoes/{id}` | detalhe | `200` ou `404 {"erro":"observação não encontrada: <id>"}` |
| `GET /instrumentos/{nome}/resumo` | resumo de um instrumento (ignora caixa) | `200` com total, `porTipo`, médias e melhor observação; `404` se nenhum registro |
| `GET /resumo` | resumo geral | `total`, `porTipo` (com zeros), `porInstrumento`, `mediaMagnitudeLimite`, `melhorQualidade`/`melhorAlvo` (a melhor noite) e `melhoresObservacoes` (top 5) |

Erros internos retornam `500 {"erro":"erro interno do servidor"}` (sem vazar detalhes).

## Persistência

Cada `POST` regrava o arquivo inteiro (escrita atômica via `.tmp` + move):
caminho da env `DADOS_JSON`, padrão `dados.json` (UTF-8, JSON indentado, **sem**
o campo `qualidade` — ele é derivado na leitura). O arquivo é ignorado pelo git.

## Exemplos reais (capturados da API rodando localmente)

Subindo com `PORT=18080` e criando uma observação:

```bash
curl -i -X POST http://localhost:18080/observacoes \
  -H "Content-Type: application/json" \
  --data-binary "@corpo.json"
```

`corpo.json`:

```json
{"alvo":"Júpiter","tipoAlvo":"planeta","instrumento":"Telescópio 70mm","magnitudeLimite":6.0,"seeing":5,"dataHora":"2026-01-15T21:30:00-03:00","notas":"GRS visível"}
```

Resposta real (`201 Created`):

```json
{"id":"3ea70190-2346-43ae-9ec7-6cb758cad6f0","alvo":"Júpiter","tipoAlvo":"planeta","instrumento":"Telescópio 70mm","magnitudeLimite":6.0,"seeing":5,"dataHora":"2026-01-15T21:30:00-03:00","notas":"GRS visível","qualidade":"excelente","notaQualidade":56.0}
```

POST inválido (`seeing: 9`) ⇒ `400 Bad Request`:

```json
{"erro":"seeing deve estar entre 1 e 5 (recebido: 9)"}
```

`GET /resumo` com esse único registro:

```json
{"total":1,"porTipo":{"planeta":1,"estrela":0,"nebulosa":0,"cometa":0,"chuvaDeMeteoros":0,"lua":0},"porInstrumento":{"Telescópio 70mm":1},"mediaMagnitudeLimite":6.0,"melhorQualidade":"excelente","melhorAlvo":"Júpiter","melhoresObservacoes":[{"id":"3ea70190-2346-43ae-9ec7-6cb758cad6f0","alvo":"Júpiter","tipoAlvo":"planeta","instrumento":"Telescópio 70mm","magnitudeLimite":6.0,"seeing":5,"dataHora":"2026-01-15T21:30:00-03:00","notas":"GRS visível","qualidade":"excelente","notaQualidade":56.0}]}
```

`GET /observacoes/nao-existe` ⇒ `404 Not Found`:

```json
{"erro":"observação não encontrada: nao-existe"}
```

E o `dados.json` gravado (note: **sem** `qualidade`):

```json
[
    {
        "id": "3ea70190-2346-43ae-9ec7-6cb758cad6f0",
        "alvo": "Júpiter",
        "tipoAlvo": "planeta",
        "instrumento": "Telescópio 70mm",
        "magnitudeLimite": 6.0,
        "seeing": 5,
        "dataHora": "2026-01-15T21:30:00-03:00",
        "notas": "GRS visível"
    }
]
```

## Estrutura do projeto

```
kotlin-ktor-observacoes-m1000/
├── build.gradle.kts / settings.gradle.kts / gradle.properties
├── gradle/wrapper/                  (Gradle 9.9.4)
├── gradlew / gradlew.bat
└── src/
    ├── main/kotlin/br/com/m1000/observacoes/
    │   ├── Main.kt                  servidor Netty, rotas, StatusPages, DTO de erro/health
    │   ├── dominio/Observacao.kt    modelo + validação + classificação + resumos (puro, sem Ktor)
    │   └── persistencia/RepositorioObservacoes.kt  arquivo JSON (env DADOS_JSON)
    └── test/kotlin/br/com/m1000/observacoes/
        ├── DominioTest.kt           JUnit 5: validações, todas as faixas de qualidade, resumos
        └── ApiTest.kt               testApplication: POST 201/400, filtros, 404s, resumos
```

O pacote `dominio` não depende de Ktor nem de I/O: toda regra de negócio
(validação, classificação, rankings e resumos) é testável sem subir servidor.

## Testes

```powershell
.\gradlew.bat clean test
```

Última execução completa neste ambiente: **BUILD SUCCESSFUL — 30 testes verdes**
(19 de domínio + 11 de API), cobrindo cada faixa da tabela de qualidade, todas as
validações, os filtros (`tipoAlvo`/`instrumento`/`de`/`ate`), o `404` de detalhe e
de instrumento, o POST com `qualidade` injetada na entrada (ignorada e recalculada)
e o resumo geral vazio/preenchido.
