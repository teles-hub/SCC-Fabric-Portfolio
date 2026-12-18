LISTA DE TESTES MANUAIS EM JOGO - SCC Fabric (Cobbleverse 1.8.0 / Cobblemon 1.8.4)
=====================================================================================
Gerada em 2026-12-10. Cobre o que a validação estática NÃO consegue provar.
Mundo sugerido: criativo, com pelo menos 2 jogadores para os testes de ACL.
Antes de começar: rode /scc power on se quiser testar energia
(ela fica desligada por padrão).

Como registrar: anote OK / FALHOU por número, com screenshot ou descrição.
Um "FALHOU" aqui vale mais que qualquer harness: mande o número e o que viu.

-------------------------------------------------------------------------------------
A. REDE, CABOS E ENERGIA
-------------------------------------------------------------------------------------
A1. Controller + storage + terminal conectados por cabo: abra o terminal e
    confirme que a rede aparece online e os itens são listados.
A2. Com /scc power on e uma fonte (gerador/bateria): monitore o consumo no
    controller enquanto liga monitor, requisitador, coletor, pedreira etc.
    Cada dispositivo deve cobrar seu custo (relatório de melhorias, item 4).
A3. Cabo entre dois blocos: os braços devem aparecer só nas faces conectadas;
    água no bloco do cabo (waterlogging) não quebra a rede.
A4. Cabo com fachada: aplicar e remover fachada mantém a conexão.
A5. Cabo em Cable Bus com partes instaladas: a face com parte hospedada não
    desconecta o conduíte central.

-------------------------------------------------------------------------------------
B. TERMINAL
-------------------------------------------------------------------------------------
B1. Clique esquerdo/direito/shift em itens da lista: retirar, depositar,
    empilhar; item retirado deve ir para o cursor (relatório item 1).
B2. Com cursor vazio: shift-clique em item da rede deve ir para o inventário.
B3. Encher balde/tanque na mão a partir da rede; com FLUIDS, pedir fluido
    (relatório item 1-3).
B4. Grade de crafting do terminal: montar receita, craftar, refill da rede.
B5. Busca e ordenação do terminal (padrão agora deve ser "amount", sem
    lembrar a busca - relatório item 10).

-------------------------------------------------------------------------------------
C. REQUISITADOR
-------------------------------------------------------------------------------------
C1. Tela: 6 linhas; definir item, quantidade, intervalo, lote, ligar/desligar;
    os valores sobrevivem a fechar e reabrir.
C2. Com terminal na mesma rede: um pedido gera job de crafting.
C3. Linha em modo fluido: o "have" deve contar tanques (mB), não itens, e o
    pedido deve reabastecer o fluido (relatório item 3).
C4. Pedido grande (>1M) e item com componentes (encantado etc.): teto e
    preservação do stack (relatório item 11).

-------------------------------------------------------------------------------------
D. PEDREIRA
-------------------------------------------------------------------------------------
D1. Colocar a pedreira virada para a área, ajustar os campos, aplicar survey,
    ligar. A tela deve mostrar energia, custo e estatísticas.
D2. Área com água/lava:
    - sem cartões: blocos de fluido são pulados;
    - cartão FLUIDS: fluido vai para a rede (tanque) e o bloco é removido;
    - replaceFluids ligado: a borda da área é selada (pedra/cobble) e não vaza
      mais fluido para dentro.
D3. Cartão FILL: minerar pedra -> a posição é repreenchida com filler.
D4. Areia/cascalho acima da área: ao completar a área, os blocos caídos são
    limpos (status "settling" deve aparecer).
D5. Cartão SMELT: minério sai como lingote.
D6. RefillPit: ligar e ver buracos reabastecidos.
D7. Cartão ORBITAL: pedreira orbital gera minérios sem cavar.
D8. Tela da pedreira: aba de estimativa por minério e avisos de estado
    (relatório item 13).

-------------------------------------------------------------------------------------
E. REI / JEI
-------------------------------------------------------------------------------------
E1. Abrir o REI e ver as receitas/categoria SCC.
E2. Transferir receita do REI para o terminal, o requisitador e o crafting
    terminal; o servidor deve validar a grade antes de mexer no estoque.
E3. Tooltip de estoque da rede ao passar o mouse num item (terminal wireless;
    relatório item 8).

-------------------------------------------------------------------------------------
F. WIRELESS E SEGURANÇA
-------------------------------------------------------------------------------------
F1. Terminal wireless + antena + transmissor: linkar e usar à distância.
F2. Multijogador: jogador 2 tenta abrir/usar o terminal wireless do jogador 1.
    Hoje é owner-only no port (relatório item 7: o original permite membros
    confiáveis) - anote o que aconteceu.
F3. Pick rápido do terminal wireless em tecla (relatório item 14).

-------------------------------------------------------------------------------------
G. GUIA, CONFIGURAÇÕES E MÁQUINAS
-------------------------------------------------------------------------------------
G1. Guia: capítulos estelares e seção Powah devem mostrar "indisponível";
    os demais capítulos abrem.
G2. Tela de configurações: cada toggle listado altera o config; reabrir e
    confirmar persistência (relatório item 9).
G3. Processing calculator: combustível por item; overlays de porta no mundo
    (relatório item 2).
G4. Order timeout (F7): definir tempo e ver o lock respeitar; "never" e
    valores > 2h (relatório item 6).
G5. Marcador de máquinas adormecidas no mundo (relatório item 18).

-------------------------------------------------------------------------------------
H. JÁ SABIDAMENTE LIMITADO (não precisa reportar de novo)
-------------------------------------------------------------------------------------
- Energia desligada por padrão (decisão do usuário).
- Soquete Energizante inerte (Powah não existe no Cobbleverse).
- Sistema estelar/cósmico fora de escopo.
- O cabo conecta por porta recíproca por face; o original conecta qualquer
  NetworkNode em qualquer face - decisão pendente de teste.
- Com Sodium, o design do pincel pode não renderizar (validar com e sem).


--------------------------------------------------------------------------
TAREFAS EM ABERTO
- [ ] Rodar a lista no cliente (Cobbleverse 1.8.1) e marcar OK/FALHOU.


===========================================================================
ADENDO 2026-12-12 - itens novos (SCC 1.7.1 / trilha F)
===========================================================================
I. GREAT CRAFTER MULTIBLOCO
I1. Big (3x3): nucleo no centro, 8 Crafter Lattice ao redor, 1 Crafter Spire
    em cada canto. A tela deve mostrar 'formado' e capacidade 9x a do crafter
    da tier; quebrar uma peca deve desformar e zerar a capacidade.
I2. Huge (5x5): 24 lattices + 2 spires empilhadas por canto; capacidade 25x.
I3. Cabo conectado em qualquer lattice/spire formado.
I4. Abrir a GUI do nucleo e conferir slots ocupados / capacidade.

J. COMANDOS E DIAGNOSTICO
J1. /scc profile on, jogar um pouco, /scc profile (janela de relatorio), off, reset.
J2. /scc selftest (jogador) e /scc order (subcomandos/sugestoes).
J3. /scc balance e recarga de datapack (reload) aplicando o balanceamento.

K. RENDER E CLIENTE
K1. Terminal wireless na mao: pose do braco e camada do item (WirelessPose).
K2. Storage: barra/simbolos de preenchimento (StorageFillRenderer).
K3. Tooltip das telas SCC com as cores novas.
K4. Fachada 3D do item (fora da GUI) e chave de x-ray do wrench.
K5. Receitas de mods com chance: o tooltip deve mostrar a chance (ChanceReader).

L. MIGRACAO E SUBREDE
L1. Calculadora legada no mundo: converter e ver o aviso unico no chat/toast.
L2. Interface usada como subrede pelo storage connector (itens e fluidos).

M. MENU DE RECEITA CUSTOMIZADA
M1. Abrir o editor pelo botao da Processing Calculator (agora via menu do servidor).
M2. Botoes de livro proprio / tambem JEI / voltar e link de porta.

===========================================================================
ADENDO 2026-12-17 - auditoria de segurança (ACL) e estabilização
===========================================================================
N. ACL COM SECURITY LIGADA
Pré-requisito: /scc (comando de config) com security=true, 2 jogadores
(jogador A = dono do controller, jogador B = convidado), controller + terminal.
N1. B sem direitos tenta abrir o terminal, a requester e um monitor:
    a mensagem "security denied" deve aparecer e o menu não deve abrir.
N2. B tenta retirar item do terminal (saque) e depositar (shift-clique e
    depósito pelo hand): cada operação deve respeitar TAKE/PUT.
N3. B abre a GUI do controller e tenta mudar config/upgrade: deve ser negado
    (BUILD/manage). A dona A consegue.
N4. B usa o módulo virtual (slots de módulo) de uma máquina: instalar e
    ordenar devem ser negados sem BUILD/ORDER; A consegue.
N5. B tenta pedir crafting pelo terminal (order book / craft plan):
    negado sem ORDER; A consegue.
N6. Com security=false, todos os testes acima devem funcionar para B
    (comportamento padrão preservado).
N7. Alterar security no config em runtime e repetir N1: a mudança deve
    valer imediatamente (SccServerConfig é a fonte única da verdade).
N8. B com BUILD abre a Requester; A remove o BUILD de B; B tenta mudar uma
    regra: deve ser negado no servidor (revalidação do menu, divergência
    documentada do original).
N9. Editar o filtro da Breaking Calculator: só com BUILD (como o
    ConnectorFilterPayload original).
N10. Pedreira com controller na rede e security=true: um jogador trusted
    com BUILD abre a GUI; sem BUILD é negado com a mensagem de segurança.
    Sem controller, só o dono (ou admin) edita. Com security=false, todos.

O. ENERGIA COM O CONFIG
O1. Com power=false (padrão): o controller fica online, nada é cobrado.
O2. Com power=true: o controller cobra consumo e pode ficar offline sem
    bateria; a GUI reflete o estado.
O3. Alterar powerFactor/controllerCapacity/controllerTransfer no config em
    runtime: o próximo ciclo de cobrança do controller deve usar os valores
    novos (sem precisar quebrar/recolocar o bloco).

===========================================================================
ADENDO 2026-12-18 - familia de paineis (wall panels)
===========================================================================
Familia coberta: wall_terminal, wall_crafting_terminal, security_terminal,
wall_redstone_emitter, storage_connector, calculator_monitor, storage_monitor,
crafting_monitor, wall_processing_calculator (todas as tiers),
wall_transfer_calculator (todas as tiers).
Sempre que possivel, usar uma copia do mundo; nao salvar o mundo original.

P. COLOCACAO BASICA
P1. Para cada painel: clicar numa face lateral de um bloco solido com o item.
    O painel deve aparecer na face clicada, com o encaixe (neck) so quando
    houver cabo, e a caixa de colisao deve coincidir com o modelo visivel.
P2. Repetir em chao (face de cima) e teto (face de baixo): orientacao e
    colisao corretas.
P3. Repetir nas 6 faces de um cabo: o painel deve montar no lado clicado.
P4. Colocar dois paineis no mesmo cabo em lados diferentes; colocar um
    terceiro no mesmo lado: deve ser recusado sem consumir o item.
P5. Quebrar o cabo: os paineis devem cair como itens completos (sem perder
    configuracao) e a rede nao pode ficar com partes orfas.

Q. CONECTORES EXTERNOS (baú, barril, tanque, bateria)
Q1. Colocar o storage_connector na face de um bau simples: a placa deve ficar
    encostada no bau e o menu deve listar o inventario; depositar e retirar.
Q2. Bau duplo: dois conectores no mesmo bau devem contar UMA vez no resumo de
    armazenamento; itens nao podem duplicar.
Q3. Barril e bau de madeira diferente: mesmo teste de Q1.
Q4. Conector de fluido num tanque e conector de energia numa bateria:
    depositar e retirar; conferir os totais no painel de armazenamento.
Q5. Alternar o modo do conector (import/export/both) e conferir que a leitura
    (contagem) e a escrita respeitam o modo.
Q6. Salvar e recarregar o mundo: o conector deve continuar apontando para o
    mesmo inventario e transferindo.
Q7. Remover o bau (com o conector no lugar): o conector nao pode duplicar
    itens nem derrubar o servidor; ao recolocar um bau, a conexao volta.
Q8. Quebrar o conector: o bau permanece intacto e os itens nao duplicam.

R. MONITORES E TERMINAIS DE PAREDE
R1. calcular_monitor/storage_monitor/crafting_monitor: colocar em parede e em
    cabo; abrir o menu; conferir conteudo exibido.
R2. wall_terminal e wall_crafting_terminal: abrir, sacar, depositar,
    shift-clique; crafting na grade do wall_crafting_terminal.
R3. security_terminal: abrir como dono; abrir como convidado sem direitos
    (negado); editar a ACL como dono.

S. SALVAR E RECARREGAR
S1. Com paineis montados (com e sem cabo), salvar e sair; reabrir o mundo:
    orientacao, conteudo, filtros e vinculos devem persistir.
S2. Repetir depois de quebrar um bau conectado: nenhum item perdido ou
    duplicado no reload.

===========================================================================
ADENDO 2026-12-18 (2) - fidelidade de braços/fachada da familia de paineis
===========================================================================
T. BRACOS, FACHADA E DROPS (paridade com o SCC 1.7.1)
T1. Painel sozinho ao lado de um cabo: o braco deve sair da face virada para o
    cabo e ter o mesmo comprimento do braco do cabo (nao um toco curto).
T2. Painel com fachada aplicada: a forma vira bloco cheio, a luz/oclusao
    acompanham e o painel continua funcionando; remover a fachada volta a
    forma fina.
T3. Painel na agua: waterlogging preservado, sem quebrar bracos ao redor.
T4. Girar/mirar o storage_connector com wrench: a face do inventario e os
    bracos acompanham (sem inverter a face apontada para o bau).
T5. Quebrar painel montado em cabo: deve dropar o item do painel, a fachada
    (se houver) e um cabo quando a parte pertence a um caminho de cabo; nao
    pode duplicar itens.
T6. Colocar um monitor/painel em Cable Bus com cabo presente: NECK ligado e
    bracos proprios desligados (o bus desenha a fiacao); remover o cabo desliga
    o NECK sem apagar a parte.
T7. Recarregar o mundo com paineis ao lado de cabos: os bracos devem ser
    recalculados (nenhum braco fantasma ou faltando).

===========================================================================
ADENDO 2026-12-18 (3) - snapshots incrementais do terminal
===========================================================================
Pré-requisito: cliente e servidor com o mesmo build (o formato do payload
mudou de forma incompatível).

U. ATUALIZAÇÃO INCREMENTAL DO TERMINAL
U1. Abrir o terminal e sacar/depositar itens: a grade deve atualizar logo
    após a ação, com a contagem certa e sem itens fantasma.
U2. Fechar e reabrir o terminal: o conteúdo deve vir completo e correto
    (o primeiro snapshot depois de reabrir não tem base).
U3. Com dois terminais na mesma rede, abrir um, abrir o outro e voltar ao
    primeiro: cada tela deve mostrar a rede certa, sem misturar o conteúdo
    do terminal anterior.
U4. Com o terminal aberto, trocar de dimensão (portal ou teleporte): a tela
    deve continuar correta; no próximo pedido o servidor manda snapshot
    completo, porque a base da dimensão anterior não serve mais.
U5. Terminal wireless aberto fora de alcance: as ações devem falhar como
    antes e a grade não pode aplicar um delta errado; ao voltar ao alcance,
    o próximo pedido periódico recupera o conteúdo.
U6. Dois jogadores com o terminal aberto ao mesmo tempo: cada um vê a
    própria tela atualizar; o que um saca/deposita deve aparecer para o
    outro no próximo pedido periódico, sem erro no log do servidor.
U7. Com TAKE concedido e o terminal aberto, revogar TAKE (jogador 2 ou
    security terminal): o próximo saque deve ser negado com a mensagem de
    segurança e a grade deve continuar coerente, sem itens fantasmas.
U8. Deixar o terminal aberto e parado por mais de 60 s: a tela deve
    continuar funcionando; o próximo pedido volta a receber snapshot
    completo (o estado retido expira por inatividade) e nada deve quebrar.
