# Desempenho e otimização - SCC Fabric

Status: **medição em jogo não executada neste ambiente**.
O ambiente de trabalho não tem cliente Minecraft/Cobbleverse nem as ferramentas
rodando sobre o jogo, então nenhuma métrica de FPS, frametime, MSPT, TPS, GC ou
heap foi coletada. Nenhum número deste documento é medido.

## Otimizações implementadas (2026-12-18, sem medição)

| Item | Arquivo | Mudança |
|---|---|---|
| C3 | `CraftingMonitorRenderer` | Parsing das linhas do monitor em cache por BlockEntity, invalidado quando `lines()` muda. |
| C4 | `CalculatorMonitorRenderer`, `StorageMonitorRenderer`, `MonitorIcons` | Ícones (`StackKey.decode`/`display`) e bucket em cache LRU limitado; string de padding constante. |
| C6 | `MachineOverviewScreen` | Lista reconstruída/ordenada só quando a revisão do servidor, o filtro, a ordenação ou a posição do jogador (sort "near") mudam. |
| C7 | `SccNetworkTerminalScreen`, `PinRow` | Uma varredura de rede por 500 ms compartilhada (antes: por frame); totais source/soul por snapshot; relatório de jobs e de pins com janela de 100 ms. |
| C8 | `JobsPanel` | Reaproveita a view do terminal em vez de escanear a rede de novo a cada 500 ms. |
| C2 | `SccFacadeRenderer` | `RandomSource` único do render thread em vez de um por fachada por frame. |
| C1 | `SccCableBusRenderer` | Máscaras perpendiculares e offsets por facing/tier pré-computados. O desenho das partes continua por BER: modelos baked não são possíveis no Fabric (até 6 partes por face, de qualquer tipo de `SccNetworkBlockEntity`, cada uma com estado próprio, mais fachada arbitrária tornam o visual combinatório, e não há model data por BlockEntity), então BER é a abordagem correta. Seis ajustes mecânicos, revisados como preservando comportamento: R1 push/pop de pose interna só quando `inset > 0`; R2 sem alocação de `Vector3f` por frame nos offsets não espelhados; R3 `Direction[]` em cache em vez de clones de `Direction.values()`; R4 `BlockEntityRenderDispatcher` vindo do `Context` do renderer em vez de `Minecraft.getInstance()` por frame; R5 checagem exata de distância ao quadrado em vez de alocar `Vec3.atCenterOf`; R6 facing calculado uma vez e reutilizado por `mirrored()`. |
| S6 | `SccCableBlock` | Cache de 64 shapes por máscara de braços (como o original). |
| S7 | `SccCableBusBlock`, `SccCableBusBlockEntity` | Shape do bus em cache validado por BlockState + estados das 6 partes. |
| S1 | `SccCableBusBlockEntity` | Payload ao cliente construído/coalescido uma vez por tick; antes era NBT completo por `setChanged`. |
| S2 | `SccCableBusBlockEntity` | Invalidação do cache de rede só em mudança de topologia (parte adicionada/removida, cabo). Conteúdo não invalida mais. |
| S3 | `SccNetworkCache`, `SccNetworkScanner`, `SccTopologyIndex` | Uma caminhada de grafo por componente; outras origens reconstroem a view a partir da topologia compartilhada, só se todos os chunks estiverem carregados. |
| S5 | `SccNetworkView`, `SccRequesterBlockEntity` | `countAll` faz uma varredura de endpoints para várias chaves; o requester usa uma passada para todas as linhas. |
| S8 | `SccTerminalSnapshots` | Label de item e id de fluido pré-computados antes da ordenação (antes: por comparação). Envio incremental: o servidor mantém um stream por jogador, chaveado por dimensão + posição do terminal, com revisão monotônica; manda um snapshot completo e limitado quando não há base, quando a base do cliente está velha ou quando mais de `SccTerminalSnapshots.INCREMENTAL_LIMIT` (256) entradas mudaram ou sumiram, um delta caso contrário, e nada quando o conteúdo é idêntico. O cliente só aplica o delta quando a revisão-base bate com o snapshot da tela aberta ou com a entrada do `ClientTerminalCache` para a mesma posição; delta com base errada é descartado e recuperado no próximo pedido periódico; delta nunca é gravado no `ClientTerminalCache`. |

Os testes automatizados cobrem os caches de geometria (`SccShapeCacheTest`), o
índice de topologia (`SccTopologyIndexTest`), propriedades/braços dos painéis
(`PanelFamilyTest`), as regras de estado (`SccPanelPropsTest`) e os snapshots
incrementais do terminal (`TerminalSnapshotDeltasTest`,
`TerminalSnapshotStreamsTest`, `TerminalSnapshotPayloadCodecTest`).

Pendente de profiling: S4 (relatório compartilhado por parede), S10/S11/C5/M1
(baixo impacto).

S4 não foi aplicado. O relatório de cada membro da parede depende do histórico
local (`loads`, `sinceReport`) e é persistido em NBT; compartilhá-lo congelaria
a contagem de carga dos membros e mudaria o que aparece depois de desmontar a
parede. O `jobs(view)` só é calculado pelo mestre, então um cache compartilhado
teria pouco ganho. Sem cliente Minecraft nem medição neste ambiente, o S4 fica
pendente de validação em jogo.

O envio incremental de S8 foi implementado (ver a linha S8 da tabela), mas não
validado em jogo (sem cliente Minecraft neste ambiente). O formato do protocolo
mudou de forma incompatível: `TerminalSnapshotRequestPayload` ganhou
`baseRevision` e `TerminalSnapshotPayload` ganhou `baseRevision` e
`removedKeys`, então cliente e servidor precisam ser o mesmo build. Limitações
conhecidas: mudanças só de label/exibição só são detectadas em snapshot
completo (a base retida guarda contagens/tipos); o estado retido é limitado a
8192 chaves por jogador (acima disso o stream volta a snapshot completo); e os
números de revisão recomeçam depois de um reset do stream.

O C1 está fechado como BER (a abordagem correta no Fabric). Os ajustes
R1-R6 não foram validados por profiling em jogo (análise estática apenas), e
os itens de risco médio do renderer (culling por bloco, tesselação por
`renderBatched`/`checkSides`, memoização por parte, overdraw sob fachada
sólida) foram deliberadamente deixados de fora.

## O que foi feito (análise estática)

| Área | Observação estática |
|---|---|
| `SccNetworkCache` | Cache por dimensão com TTL de 10 ticks, teto de 4096 entradas, purga de expiradas e vistas fracas. Invalidação por dimensão em mutação de topologia - conservadora e correta. |
| `SccRequesterBlockEntity` | Tick a cada 20 ticks por posição (modulo), sem varredura por tick. |
| `SccNetworkView` | Índices de estoque memoizados por versão/tick; `itemContents()` aloca um mapa por chamada e `count(key)` percorre os endpoints de leitura - candidatos a profiling, sem evidência de gargalo. |
| Energia | Agregados usam a lista deduplicada de conectores (`countedConnectors`); a leitura de energia agregada é O(nº de endpoints), chamada em snapshots/monitores com throttle e na cobrança do controller. |
| `PowerLedger` / controller | Cobrança a cada `BILL_EVERY` ticks, não por tick; `recount` só quando a vista ou o `powerFactor` mudam. |
| `SccAutocraftingScheduler` | Trabalho dirigido por jobs ativos, com barreiras de save apenas em transições duráveis. |

Nenhuma otimização especulativa foi aplicada: a regra do projeto é otimizar
somente com gargalo medido.

## Procedimento de medição

### 1. Preparação do ambiente

- Cópia de segurança do mundo de testes (o original nunca é aberto nos testes).
- Uma cópia independente do mesmo estado inicial por cenário, para que um teste
  não altere as condições do seguinte.
- Registrar por execução: lista de mods e versões, versão da JVM e argumentos,
  heap (`-Xmx`), hardware, distância de renderização/simulação e configurações
  gráficas. Manter tudo igual entre comparações.
- Java 21 é o alvo do mod (o build local usa a JVM instalada; a release é Java 21).

### 2. Comandos confirmados

Spark (Fabric; sintaxe conforme a documentação oficial https://spark.lucko.me/docs/Command-Usage):

- Cliente modded usa `/sparkc`; servidor (inclusive integrado) usa `/spark`.
- `/spark tps` - TPS e uso de CPU.
- `/spark health show` - relatório de TPS/CPU/memória/disco (`--memory` para heap).
- `/spark tickmonitor --threshold-tick <ms>` - registra ticks acima do limite (toggle).
- `/spark profiler start --timeout 120` - perfil de CPU por 120 s (`--alloc` para alocações).
- `/spark profiler stop` - para e abre o resultado no viewer.
- `/spark gc` e `/spark gcmonitor` - histórico e monitor de GC.
- `/spark heapsummary` / `/spark heapdump` - resumo e dump de heap.

JFR (JDK; `jcmd` fica em `%JAVA_HOME%\bin`):

- Na inicialização:
  `-XX:StartFlightRecording=name=scc,settings=profile,filename=scc.jfr,dumponexit=true`
- Em runtime: `jcmd <pid> JFR.start name=scc settings=profile duration=180s filename=scc.jfr`
  e `jcmd <pid> JFR.dump name=scc filename=scc.jfr`.
- Log de GC: `-Xlog:gc*:file=gc.log:time,uptime,level,tags`.
- Heap a quente: `jcmd <pid> GC.heap_info`.

VisualVM (ou equivalente) pode anexar à mesma JVM para CPU/memória/thresholds,
sem instalar nada no mod.

O `/scc profile on|report|off|reset` do próprio SCC continua disponível para
medir as marcações internas do mod.

### 3. Cenários

Para cada cenário, rodar pelo menos 3 minutos e repetir 2 vezes:

1. Mundo carregado sem redes SCC ativas (linha de base).
2. Rede SCC pequena.
3. Rede SCC grande.
4. Muitos cabos e Cable Bus.
5. Vários Storage Connectors.
6. Máquinas e energia ativas.
7. Jobs de crafting em execução.
8. Vários Requesters.
9. Pedreira em operação.
10. Região com muitos Pokémon/entidades.
11. Exploração e carregamento de chunks novos.
12. Tudo junto (SCC + Cobblemon).

### 4. Métricas a registrar

FPS médio; frametime P50/P95/P99; frames > 50 ms e > 100 ms; MSPT P50/P95/P99;
TPS; pausas e frequência de GC; heap usado/após GC; métodos mais custosos no
Spark; tempo por sistema SCC no `/scc profile`.

## Limitações atuais

- Sem medição, não há alegação de ganho de desempenho.
- Stutters com Cobblemon/Cobbleverse não podem ser atribuídos ao SCC (nem
  descartados) sem o perfil do ambiente completo.
