#!/usr/bin/env python3
"""
Teste de uso do APK de release (otimizado pelo R8) no emulador, com capturas de tela.

1. Gera PDFs de exemplo com conteúdo de estudo da PRF (e anotações) usando PyMuPDF.
2. Instala o APK e abre os PDFs como uma pessoa faria (intent VIEW), navegando
   pelo leitor, pela busca, pela biblioteca e pelos ajustes.
3. Tira capturas de tela. Normalmente (CAPTURAS=rapido) o roteiro completo roda só no
   tablet deitado escuro (o jeito da Gisa usar) e as outras telas só conferem o layout:
   tablet em pé, celular e tema claro. Com CAPTURAS=completo, tudo em todas as telas e
   nos dois temas (bem mais demorado; use ao mexer no visual).
4. Falha (exit 1) se o app fechar com erro em qualquer momento: isso barra a release.

Uso: CAPTURAS=rapido|completo capturas.py <apk> <pasta-de-saida>
"""
import os
import re
import subprocess
import sys
import time
import urllib.parse
import xml.etree.ElementTree as ET

import pymupdf as fitz  # PyMuPDF

PKG = "com.johankrs.pdfg"
ACTIVITY = f"{PKG}/.MainActivity"
REMOTE_DIR = f"/storage/emulated/0/Android/data/{PKG}/files"

# (nome, largura x altura na posição em que a pessoa segura, densidade)
SCREENS = [
    ("tablet-deitado", (2560, 1600), 320),
    ("tablet-em-pe", (1600, 2560), 320),
    ("celular", (1080, 2400), 420),
]

# O que cada tela faz além de abrir o leitor:
# anotar (ferramentas, seleção, mover), busca, biblioteca, opcoes (segurar um PDF), ajustes.
TUDO = {"anotar", "busca", "biblioteca", "opcoes", "ajustes"}
if os.environ.get("CAPTURAS", "rapido") == "completo":
    PLAN = [("yes", s, TUDO) for s in SCREENS] + [("no", s, {"busca", "biblioteca", "ajustes"}) for s in SCREENS]
else:
    PLAN = [
        ("yes", SCREENS[0], TUDO),
        ("yes", SCREENS[1], {"biblioteca"}),
        ("yes", SCREENS[2], set()),
        ("no", SCREENS[0], {"biblioteca"}),
    ]

warnings = []


def log(msg):
    print(msg, flush=True)


def warn(msg):
    warnings.append(msg)
    log(f"AVISO: {msg}")


def adb(*args, timeout=60):
    r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
    return r.stdout + r.stderr


def sh(cmd, timeout=60):
    return adb("shell", cmd, timeout=timeout)


# ---------------------------------------------------------------- PDFs de exemplo

SECTIONS = [
    ("Tacógrafo na abordagem", [
        "O tacógrafo, chamado no CTB de registrador instantâneo inalterável de velocidade e tempo, é a principal "
        "prova para conferir a velocidade e a jornada do condutor de veículo de carga.",
        "Art. 105. São equipamentos obrigatórios dos veículos, entre outros a serem estabelecidos pelo CONTRAN: "
        "(...) II - para os veículos de transporte e de condução escolar, os de transporte de passageiros com mais "
        "de dez lugares e os de carga com peso bruto total superior a quatro mil, quinhentos e trinta e seis "
        "quilogramas, equipamento registrador instantâneo inalterável de velocidade e tempo.",
        "Vale para qualquer caminhão. Na abordagem, o policial verifica se o equipamento está presente, "
        "funcionando e com a verificação do Inmetro em dia, e analisa o registro das últimas 24 horas para "
        "checar excesso de velocidade e o respeito ao tempo de direção do art. 67-C.",
        "Se o equipamento obrigatório estiver ausente, ineficiente ou inoperante, a conduta se enquadra no "
        "art. 230, IX, com retenção do veículo para regularização.",
    ]),
    ("Excesso de peso", [
        "A pesagem confere o peso bruto total e o peso por eixo. A tolerância é definida pelo CONTRAN e o "
        "excesso gera multa proporcional ao peso excedente, além da retenção até o transbordo.",
        "O policial confere a nota fiscal e o manifesto da carga, e compara com a capacidade indicada no CRLV. "
        "Na prova, separe bem a penalidade (a multa) da medida administrativa (retenção e transbordo).",
    ]),
    ("Transbordo da carga", [
        "Quando o excesso de peso passa da tolerância, o veículo só segue viagem depois do remanejamento ou "
        "transbordo da carga excedente, por conta do transportador.",
        "A liberação fica registrada no auto de infração e o veículo é pesado de novo antes de seguir.",
    ]),
    ("Tempo de direção", [
        "O motorista profissional não pode dirigir por mais de cinco horas e meia ininterruptas na condução de "
        "veículo de carga, e deve descansar 30 minutos a cada seis horas.",
        "O descanso pode ser fracionado. O tempo de direção é conferido no tacógrafo e no diário de bordo, "
        "e a velocidade registrada também entra na análise.",
    ]),
    ("Produtos perigosos", [
        "O transporte de produtos perigosos exige rótulos de risco, painéis de segurança, ficha de emergência "
        "e condutor com curso específico (MOPP).",
        "Na abordagem, a guarnição mantém distância segura e confere a documentação antes de qualquer outra ação.",
    ]),
    ("Questões comentadas", [
        "Questão 12: o tacógrafo é obrigatório para veículo de carga com PBT acima de 4.536 kg. Certo.",
        "Questão 13: a ausência de tacógrafo gera apenas advertência por escrito. Errado: a conduta é infração "
        "com retenção do veículo, e o excesso de velocidade registrado é autuado à parte.",
    ]),
]


def write_pages(doc, sections, chapter):
    for i, (title, paras) in enumerate(sections):
        page = doc.new_page(width=595, height=842)
        page.insert_text((72, 62), f"CAPÍTULO {chapter + i // 2} · FISCALIZAÇÃO DE CARGAS", fontname="hebo", fontsize=9)
        page.insert_text((72, 96), title, fontname="hebo", fontsize=22)
        y = 122
        for p in paras:
            box = fitz.Rect(72, y, 523, 800)
            rest = page.insert_textbox(box, p, fontname="tiro", fontsize=11.5, lineheight=1.45)
            if rest < 0:
                break
            y += (box.height - rest) + 10
        page.insert_text((290, 812), str(doc.page_count), fontname="tiro", fontsize=9)


def make_pdf(path, chapters, annotate=False):
    doc = fitz.open()
    for ch in range(chapters):
        write_pages(doc, SECTIONS, 9 + ch * 3)
    if annotate:
        page = doc[0]

        def mark(text, kind, color):
            quads = page.search_for(text, quads=True)
            if not quads:
                return
            q = quads[:1]
            a = {"hl": page.add_highlight_annot, "ul": page.add_underline_annot, "st": page.add_strikeout_annot}[kind](q)
            a.set_colors(stroke=color)
            a.update()

        mark("tacógrafo", "hl", (1, 0.84, 0.04))
        mark("jornada do condutor", "ul", (0.9, 0.22, 0.21))
        mark("peso bruto total", "hl", (0.36, 0.88, 0.54))
        mark("Vale para qualquer caminhão.", "st", (0.13, 0.13, 0.13))
        top = page.search_for("Art. 105")
        bottom = page.search_for("velocidade e tempo.")
        if top and bottom:
            r = page.add_rect_annot(fitz.Rect(64, top[0].y0 - 8, 531, bottom[-1].y1 + 8))
            r.set_colors(stroke=(1, 0.35, 0.12))
            r.set_border(width=2)
            r.update()
        end = page.search_for("regularização")
        y = (end[-1].y1 if end else 420) + 34
        ft = page.add_freetext_annot(fitz.Rect(72, y, 330, y + 26), "PBT acima de 4.536 kg = tacógrafo!",
                                     fontsize=12, fontname="Helv", text_color=(0.1, 0.1, 0.1))
        ft.update()
        ln = page.add_line_annot(fitz.Point(340, y + 13), fitz.Point(430, y - 18))
        ln.set_line_ends(fitz.PDF_ANNOT_LE_NONE, fitz.PDF_ANNOT_LE_OPEN_ARROW)
        ln.set_colors(stroke=(0.1, 0.1, 0.1))
        ln.set_border(width=2)
        ln.update()
        ink = page.add_ink_annot([[(380 + k * 3, y + 52 + 6 * __import__("math").sin(k / 3)) for k in range(40)]])
        ink.set_colors(stroke=(0.12, 0.53, 0.9))
        ink.set_border(width=2)
        ink.update()
    doc.save(path)
    doc.close()


# ---------------------------------------------------------------- Interface

def dump():
    for _ in range(5):
        out = sh("uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1; cat /data/local/tmp/ui.xml")
        i = out.find("<?xml")
        if i < 0:
            i = out.find("<hierarchy")
        if i >= 0:
            try:
                return ET.fromstring(out[i:].strip())
            except ET.ParseError:
                pass
        time.sleep(1)
    return None


def find(pred):
    root = dump()
    if root is None:
        return None
    for n in root.iter("node"):
        if pred(n):
            return n
    return None


def desc(d):
    return lambda n: n.get("content-desc") == d


def text(t):
    return lambda n: n.get("text") == t


def label(t):
    """Texto visível ou descrição (botões só com ícone)."""
    return lambda n: n.get("text") == t or n.get("content-desc") == t


def cls(c):
    return lambda n: n.get("class") == c


def wait_for(pred, timeout=20):
    end = time.time() + timeout
    while time.time() < end:
        n = find(pred)
        if n is not None:
            return n
        time.sleep(1)
    return None


def tap(n):
    x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", n.get("bounds")))
    sh(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")


def tap_if(pred, what):
    n = find(pred)
    if n is None:
        warn(f"não achei {what}")
        return False
    tap(n)
    return True


def bounds(n):
    return tuple(map(int, re.findall(r"-?\d+", n.get("bounds"))))


def long_press(n, ms=900):
    x1, y1, x2, y2 = bounds(n)
    x, y = (x1 + x2) // 2, (y1 + y2) // 2
    sh(f"input swipe {x} {y} {x} {y} {ms}")


def back():
    sh("input keyevent 4")
    time.sleep(1.2)


def keyboard_shown():
    return "mInputShown=true" in sh("dumpsys input_method")


def shot(out_dir, name):
    path = os.path.join(out_dir, f"{name}.png")
    with open(path, "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, timeout=60)
    log(f"captura: {name}")


def natural_size():
    """Tamanho físico da tela, na orientação natural do aparelho."""
    m = re.search(r"Physical size: (\d+)x(\d+)", sh("wm size"))
    return (int(m.group(1)), int(m.group(2))) if m else (0, 0)


def set_screen(tag, want, dpi):
    """Simula a tela pedida: tamanho na orientação natural + girar quando precisa."""
    w, h = want
    nw, nh = natural_size()
    natural_landscape = nw > nh
    rotate = (w > h) != natural_landscape
    size = f"{h}x{w}" if rotate else f"{w}x{h}"
    sh("settings put system accelerometer_rotation 0")
    sh(f"settings put system user_rotation {1 if rotate else 0}")
    log(f"{tag}: físico {nw}x{nh}; wm size {size} {sh(f'wm size {size}').strip()} / densidade {dpi} {sh(f'wm density {dpi}').strip()}")
    time.sleep(3)
    root = dump()
    node = next(root.iter("node"), None) if root is not None else None
    bounds = node.get("bounds") if node is not None else "?"
    log(f"{tag}: tela agora {bounds} ({sh('wm size').strip()})")
    # A barra de navegação do Android fica fora da área do app (por isso a altura é um pouco menor).
    nums = [int(x) for x in re.findall(r"\d+", bounds)]
    if len(nums) != 4 or nums[2] != w or not (h - 200 <= nums[3] <= h):
        warn(f"{tag}: a tela ficou {bounds}, esperava {w}x{h}")


def push_docs(tmp, docs):
    """Copia os PDFs para a pasta do app (Android/data/<pacote>/files).

    No Android 11 o shell não tem acesso a essa pasta, então usamos o adb como root
    (o emulador permite) e gravamos direto no armazenamento interno, com o dono e o
    grupo da pasta do app, para o app conseguir ler.
    """
    log(adb("root").strip())
    adb("wait-for-device", timeout=120)
    time.sleep(3)
    if sh("id -u").strip() != "0":
        warn("o adb não virou root; os PDFs não serão copiados")
        return
    base = f"/data/media/0/Android/data/{PKG}"
    lower = f"{base}/files"
    owner = sh(f"stat -c %u:%g '{lower}'").strip()
    log(f"pasta do app: {lower} ({owner})")
    if not re.fullmatch(r"\d+:\d+", owner):
        warn(f"a pasta do app não existe: {owner}")
        return
    for name in docs:
        dest = f"{lower}/{name}"
        log(adb("push", os.path.join(tmp, name), dest).strip())
        sh(f"chown {owner} '{dest}'")
        sh(f"chmod 660 '{dest}'")
    sh(f"restorecon -R '{base}'")
    listing = sh(f"ls -lZ '{lower}'")
    log(listing)
    for name in docs:
        if name not in listing:
            warn(f"o PDF {name} não foi copiado para o emulador")


def open_pdf(name):
    uri = "file://" + REMOTE_DIR + "/" + urllib.parse.quote(name)
    sh(f"am start -W -a android.intent.action.VIEW -t application/pdf -d '{uri}' -f 0x10008000 -n {ACTIVITY}")


def check_alive(step):
    crash = adb("logcat", "-d", "-b", "crash")
    if PKG in crash:
        log("=== O APP FECHOU COM ERRO ===")
        log(crash[-6000:])
        # O que o app e o sistema estavam fazendo logo antes (ajuda nos travamentos nativos).
        # Verificador de memória (malloc debug): quem liberou/estragou a memória.
        md = adb("logcat", "-d", "-b", "main", "-s", "malloc_debug:*", "DEBUG:*", "libc:*")
        if md.strip():
            log("=== malloc_debug / DEBUG ===")
            log(md[-30000:])
        main = adb("logcat", "-d", "-b", "main,system", "-t", "400")
        log("=== logcat (últimas linhas) ===")
        log("\n".join(l for l in main.splitlines() if "InputReader" not in l)[-20000:])
        with open("crash.txt", "w") as f:
            f.write(crash[-6000:])
        raise SystemExit(f"O app fechou com erro durante: {step}")


def slide_pick(out_dir, tag, button, option):
    """Segurar o botão, deslizar até a opção sem soltar e soltar em cima: escolhe e fecha (0.7.1)."""
    bx1, by1, bx2, by2 = bounds(button)
    x, y = (bx1 + bx2) // 2, (by1 + by2) // 2
    out = sh(f"input motionevent DOWN {x} {y}")
    if "Usage" in out or "Error" in out:
        log(f"{tag}: este Android não tem 'input motionevent'; pulando o deslizar até a opção")
        return
    time.sleep(1.0)
    target = wait_for(text(option), 5)
    if target is None:
        sh(f"input motionevent UP {x} {y}")
        warn(f"{tag}: segurar o botão não abriu as variações (deslizar até a opção)")
        back()
        return
    tx1, ty1, tx2, ty2 = bounds(target)
    tx, ty = (tx1 + tx2) // 2, (ty1 + ty2) // 2
    for f in (0.3, 0.6, 0.9, 1.0):
        sh(f"input motionevent MOVE {int(x + (tx - x) * f)} {int(y + (ty - y) * f)}")
    shot(out_dir, f"{tag}-1b2-deslizando-ate-opcao")
    sh(f"input motionevent UP {tx} {ty}")
    time.sleep(1.0)
    check_alive(f"{tag}: soltar em cima da opção")
    if find(text(option)) is not None:
        warn(f"{tag}: soltar em cima de '{option}' não fechou o menu")
        back()
    else:
        log(f"{tag}: deslizar e soltar em '{option}' escolheu e fechou o menu")


def annotate_page(out_dir, tag, k):
    """Segura a seta e os números para abrir as variações, desenha uma seta grossa e põe três números."""
    arrow = find(desc("Seta"))
    if arrow is None:
        log(f"{tag}: a seta não está visível nesta tela (barra rolável); pulando as anotações")
        return
    page = find(desc("Página 1"))
    if page is None:
        warn(f"{tag}: página 1 não encontrada para anotar")
        return
    px1, py1, px2, py2 = bounds(page)
    root = dump()
    sh_ = root.find("node") if root is not None else None
    screen_h = bounds(sh_)[3] if sh_ is not None else py2
    py2 = min(py2, int(screen_h * 0.85))
    pw, ph = px2 - px1, py2 - py1

    def at(fx, fy):
        return px1 + int(pw * fx), py1 + int(ph * fy)

    long_press(arrow)
    time.sleep(1.2)
    if wait_for(text("Seta grossa"), 5) is None:
        warn(f"{tag}: o menu de variações da seta não abriu")
        back()
        return
    check_alive(f"{tag}: variações da seta")
    shot(out_dir, f"{tag}-1b-variacoes-seta")
    tap_if(text("Seta grossa"), "a opção seta grossa")
    time.sleep(0.8)
    x1, y1 = at(0.12, 0.30 + 0.12 * k)
    x2, y2 = at(0.42, 0.22 + 0.12 * k)
    sh(f"input swipe {x1} {y1} {x2} {y2} 700")
    time.sleep(1.2)
    check_alive(f"{tag}: desenhar a seta")
    slide_pick(out_dir, tag, arrow, "Seta pontuda")

    num = find(desc("Números"))
    if num is None:
        warn(f"{tag}: botão de números não encontrado")
    else:
        long_press(num)
        time.sleep(1.2)
        if wait_for(text("Médio"), 5) is None:
            warn(f"{tag}: o menu de variações dos números não abriu")
            back()
        else:
            shot(out_dir, f"{tag}-1c-variacoes-numeros")
            tap_if(text("Médio"), "o tamanho médio")
            time.sleep(0.8)
            for j in range(3):
                x, y = at(0.55 + 0.1 * j, 0.26 + 0.12 * k)
                sh(f"input tap {x} {y}")
                time.sleep(0.9)
            check_alive(f"{tag}: colocar números")
    time.sleep(1.5)
    shot(out_dir, f"{tag}-1d-anotacoes")

    # Selecionar tocando o traço, arrastar e mover a ponta da seta (0.7.0).
    if tap_if(desc("Selecionar"), "a ferramenta de seleção"):
        time.sleep(0.8)
        mx, my = at(0.27, 0.26 + 0.12 * k)
        sh(f"input tap {mx} {my}")
        time.sleep(1.5)
        if wait_for(text("Apagar"), 4) is None:
            warn(f"{tag}: tocar na seta não a selecionou")
        else:
            shot(out_dir, f"{tag}-1g-seta-selecionada")
            tx, ty = at(0.27, 0.36 + 0.12 * k)
            sh(f"input swipe {mx} {my} {tx} {ty} 900")
            time.sleep(2)
            check_alive(f"{tag}: arrastar a seta")
            shot(out_dir, f"{tag}-1h-seta-arrastada")
            ex, ey = at(0.42, 0.32 + 0.12 * k)
            fx, fy = at(0.50, 0.46 + 0.12 * k)
            sh(f"input swipe {ex} {ey} {fx} {fy} 900")
            time.sleep(2)
            check_alive(f"{tag}: mover a ponta da seta")
            shot(out_dir, f"{tag}-1i-ponta-movida")
        # Número: o círculo e o número andam juntos.
        nx, ny = at(0.55, 0.26 + 0.12 * k)
        sh(f"input tap {nx} {ny}")
        time.sleep(1.2)
        if wait_for(text("Apagar"), 4) is None:
            warn(f"{tag}: tocar no número não o selecionou")
        else:
            qx, qy = at(0.62, 0.40 + 0.12 * k)
            sh(f"input swipe {nx} {ny} {qx} {qy} 900")
            time.sleep(2)
            check_alive(f"{tag}: arrastar o número")
            shot(out_dir, f"{tag}-1j-numero-arrastado")
        # Seleção por área (0.7.1): puxar um retângulo de um canto vazio pega a seta e os números.
        sh("input keyevent KEYCODE_ESCAPE")
        time.sleep(0.6)
        ax, ay = at(0.04, 0.16 + 0.12 * k)
        bx, by = at(0.80, 0.52 + 0.12 * k)
        sh(f"input swipe {ax} {ay} {bx} {by} 900")
        time.sleep(1.5)
        check_alive(f"{tag}: seleção por área")
        if wait_for(text("Apagar"), 4) is None:
            warn(f"{tag}: a seleção por área não selecionou nada")
        else:
            shot(out_dir, f"{tag}-1m-selecao-por-area")
            cx, cy = at(0.45, 0.40 + 0.12 * k)
            dx, dy = at(0.45, 0.50 + 0.12 * k)
            sh(f"input swipe {cx} {cy} {dx} {dy} 900")
            time.sleep(2)
            check_alive(f"{tag}: arrastar o grupo")
            shot(out_dir, f"{tag}-1n-grupo-arrastado")
        tap_if(desc("Selecionar"), "desligar a seleção")
        time.sleep(0.8)

    # Toque duplo sem ferramenta (0.7.1): a página 1 inteira na altura da tela.
    before = find(desc("Página 1"))
    if before is not None:
        x, y = at(0.5, 0.5)
        sh(f"input tap {x} {y} & sleep 0.12; input tap {x} {y}; wait")
        time.sleep(2)
        check_alive(f"{tag}: toque duplo")
        after = find(desc("Página 1"))
        if after is not None and bounds(after) != bounds(before):
            log(f"{tag}: toque duplo encaixou a página ({bounds(before)} -> {bounds(after)})")
            shot(out_dir, f"{tag}-1o-toque-duplo-altura")
            sh(f"input tap {x} {y} & sleep 0.12; input tap {x} {y}; wait")
            time.sleep(2)
            check_alive(f"{tag}: toque duplo de volta")
        else:
            log(f"{tag}: o toque duplo não chegou a tempo pelo adb (sem erro)")

    # Caixa de texto: o botão Inserir precisa acender ao digitar.
    if tap_if(desc("Texto"), "o botão de texto"):
        time.sleep(0.8)
        x, y = at(0.15, 0.62 + 0.08 * k)
        sh(f"input tap {x} {y}")
        if wait_for(text("Inserir texto"), 5) is None:
            warn(f"{tag}: a caixa de texto não abriu")
        else:
            shot(out_dir, f"{tag}-1k-texto-vazio")
            sh("input text Placa%sABC1D23")
            time.sleep(1)
            if keyboard_shown():
                back()
            shot(out_dir, f"{tag}-1l-texto-digitado")
            tap_if(text("Inserir"), "o botão Inserir")
            time.sleep(1.2)
            check_alive(f"{tag}: inserir texto")
            # Caixa selecionada (0.7.3): alças nos lados e o –/+ da letra ao lado do Apagar.
            if tap_if(desc("Selecionar"), "a ferramenta de seleção"):
                time.sleep(0.8)
                sx, sy = at(0.17, 0.64 + 0.08 * k)
                sh(f"input tap {sx} {sy}")
                time.sleep(1.5)
                if wait_for(desc("Letra maior"), 4) is None:
                    warn(f"{tag}: a caixa de texto selecionada não mostrou o –/+ da letra")
                else:
                    shot(out_dir, f"{tag}-1p-texto-selecionado")
                    for _ in range(2):
                        tap_if(desc("Letra maior"), "aumentar a letra")
                        time.sleep(1.2)
                    check_alive(f"{tag}: aumentar a letra")
                    shot(out_dir, f"{tag}-1q-letra-maior")
                tap_if(desc("Selecionar"), "desligar a seleção")
                time.sleep(0.8)


# ---------------------------------------------------------------- Roteiro

def main():
    apk, out_dir = sys.argv[1], sys.argv[2]
    os.makedirs(out_dir, exist_ok=True)
    tmp = "amostras"
    os.makedirs(tmp, exist_ok=True)
    docs = {
        "CTB Anotado para a PRF.pdf": (2, True),
        "Resoluções do CONTRAN (compilado).pdf": (6, False),
        "Fiscalização de cargas.pdf": (3, False),
    }
    for name, (chapters, annotate) in docs.items():
        make_pdf(os.path.join(tmp, name), chapters, annotate)

    adb("uninstall", PKG)
    log(adb("install", "-r", apk, timeout=300))
    adb("logcat", "-b", "crash", "-c")
    sh("settings put system screen_off_timeout 1800000")
    sh("input keyevent 224")  # acorda a tela
    sh("wm dismiss-keyguard")
    # Abre o app uma vez: ele cria a própria pasta no armazenamento.
    log(sh(f"am start -W -n {ACTIVITY}"))
    time.sleep(4)
    check_alive("primeira abertura")
    # Verificadores de memória: o malloc debug aparece como biblioteca carregada no processo;
    # o GWP-ASan vem do manifesto deste APK de teste (gwpAsanMode="always").
    pid = sh(f"pidof {PKG}").strip()
    maps = sh(f"cat /proc/{pid}/maps") if pid else ""
    log("malloc debug: " + ("ATIVO" if "libc_malloc_debug" in maps else "inativo") +
        " | GWP-ASan: " + ("ATIVO" if "GWP-ASan" in maps or "gwp_asan" in maps else "não visto nos mapas"))
    sh(f"am force-stop {PKG}")
    push_docs(tmp, docs)

    # Os outros PDFs entram na lista de recentes; o CTB fica por último (é o "Continuar lendo").
    for name in ["Resoluções do CONTRAN (compilado).pdf", "Fiscalização de cargas.pdf"]:
        open_pdf(name)
        if wait_for(desc("Página 1"), 25) is None:
            warn(f"o PDF {name} não abriu")
        time.sleep(2)
        check_alive(f"abrir {name}")
        back()

    bookmarked = False
    log(f"Roteiro: {os.environ.get('CAPTURAS', 'rapido')} ({len(PLAN)} telas)")
    try:
        for theme, (screen, want, dpi), steps in PLAN:
                k = [s[0] for s in SCREENS].index(screen)
                sh(f"cmd uimode night {theme}")
                theme_name = "escuro" if theme == "yes" else "claro"
                tag = f"{screen}-{theme_name}"
                set_screen(tag, want, dpi)

                open_pdf("CTB Anotado para a PRF.pdf")
                if wait_for(desc("Página 1"), 25) is None:
                    warn(f"{tag}: a página 1 não apareceu")
                time.sleep(2.5)
                if not bookmarked:
                    bookmarked = tap_if(desc("Marcar página"), "o botão de marcar página")
                    time.sleep(1)
                check_alive(f"{tag}: abrir o PDF")
                shot(out_dir, f"{tag}-1-leitor")
                if "anotar" in steps:
                    annotate_page(out_dir, tag, k)

                if "busca" in steps and tap_if(desc("Procurar"), "o botão de busca"):
                    time.sleep(1.2)
                    field = find(cls("android.widget.EditText"))
                    if field is not None:
                        tap(field)
                        time.sleep(0.5)
                        sh("input text velocidade")
                        sh("input keyevent 66")
                        time.sleep(3)
                        if keyboard_shown():
                            back()
                    else:
                        warn(f"{tag}: campo de busca não encontrado")
                if "busca" in steps:
                    check_alive(f"{tag}: buscar")
                    shot(out_dir, f"{tag}-2-busca")

                for _ in range(3):
                    if find(label("Abrir PDF")) is not None:
                        break
                    back()
                if wait_for(label("Abrir PDF"), 10) is None:
                    warn(f"{tag}: não voltou para a biblioteca")
                time.sleep(3)
                check_alive(f"{tag}: voltar para a biblioteca")
                if "biblioteca" in steps:
                    shot(out_dir, f"{tag}-3-biblioteca")
                if "opcoes" in steps:
                    row = find(text("Fiscalização de cargas"))
                    if row is not None:
                        long_press(row)
                        time.sleep(1)
                        if wait_for(text("Tirar da lista"), 5) is None:
                            warn(f"{tag}: segurar o PDF não abriu as opções")
                        else:
                            shot(out_dir, f"{tag}-3b-opcoes-do-pdf")
                            back()
                            time.sleep(0.8)

                if "ajustes" in steps and tap_if(text("Ajustes"), "a aba Ajustes"):
                    time.sleep(2)
                    check_alive(f"{tag}: abrir os ajustes")
                    shot(out_dir, f"{tag}-4-ajustes")
                    back()
    finally:
        sh("wm size reset")
        sh("wm density reset")
        sh("settings put system user_rotation 0")
        sh("cmd uimode night no")

    check_alive("final")
    log(f"Pronto. {len(os.listdir(out_dir))} capturas, {len(warnings)} avisos.")
    for w in warnings:
        log(f"  - {w}")


if __name__ == "__main__":
    main()
