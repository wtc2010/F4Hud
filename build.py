# -*- coding: utf-8 -*-
"""F4Hud build script: compile with javac against a frozen copy of the F4 mod-test
instance classpath, then package the mod jar.

Classpath resolution order:
  1. --deps-only / mod-test instance offline / version json missing -> ROOT/.deps (frozen snapshot)
  2. otherwise                                                     -> <instance>/.minecraft (live)
The instance is found via --mc-home= / F4HUD_MC_HOME, otherwise by scanning D:-Z: for a
known pack folder (USB drive removed, letters change, nothing to edit). Run
`python build.py --sync-deps` while the instance is reachable to refresh ROOT/.deps.
"""
import json, os, re, shutil, subprocess, sys, zipfile

ROOT = os.path.dirname(os.path.abspath(__file__))
DEPS = os.path.join(ROOT, '.deps')


def argval(name, default=''):
    """--name=value 优先，其次环境变量 F4HUD_<NAME>，最后用默认值。"""
    env = 'F4HUD_' + name.lstrip('-').replace('-', '_').upper()
    val = default
    for a in sys.argv[1:]:
        if a.startswith(name + '='):
            val = a.split('=', 1)[1]
    if val == default and os.environ.get(env):
        val = os.environ[env]
    return val


MC_HOME_FLAG = argval('--mc-home', '')
VERSION_ID = argval('--version-id', 'F4模组测试')
JDK = argval('--jdk', r'C:\Users\seewo\Doubao\chats\2026-10-23\new-chat-1\jdk21\jdk-21.0.13+9')
JAVAC = os.path.join(JDK, 'bin', 'javac.exe')

# 整合包可能待在任意一块盘上（U 盘换成移动硬盘、盘符变了都无所谓），按目录名扫。
INSTANCE_NAMES = ('我的世界重度机械症整合包', '机械动力：航空学')
DEFAULT_MC_HOME = os.path.join('G:\\0', INSTANCE_NAMES[0], '.minecraft')


def find_mc_home(version_id):
    """扫描各盘符找带 version_id 实例的 .minecraft；找不到返回 None。"""
    for letter in 'DEFGHIJKLMNOPQRSTUVWXYZ':
        for prefix in ('0', ''):
            for name in INSTANCE_NAMES:
                home = os.path.join('%s:\\' % letter, prefix, name, '.minecraft')
                json_path = os.path.join(home, 'versions', version_id, version_id + '.json')
                if os.path.exists(json_path):
                    return home
    return None


MC_HOME = MC_HOME_FLAG or find_mc_home(VERSION_ID) or DEFAULT_MC_HOME

TOML_ENTRY = 'META-INF/neoforge.mods.toml'

CLIENT_REL = r'net\minecraft\client\1.21.1-20240808.144430\client-1.21.1-20240808.144430-srg.jar'
NEOFORGE_REL = r'net\neoforged\neoforge\21.1.265\neoforge-21.1.265-universal.jar'

ARGS = [a for a in sys.argv[1:] if a.startswith('-')]
SYNC_DEPS = '--sync-deps' in ARGS
DEPS_ONLY = '--deps-only' in ARGS


def version_json(root):
    return os.path.join(root, 'versions', VERSION_ID, VERSION_ID + '.json')


def lib_paths(root):
    """Relative library paths (posix separators) listed by the instance json."""
    out = []
    with open(version_json(root), encoding='utf-8') as f:
        data = json.load(f)
    for lib in data.get('libraries', []):
        path = (lib.get('downloads') or {}).get('artifact', {}).get('path')
        if path:
            out.append(path)
    return out


def sync_deps():
    """Freeze the classpath into ROOT/.deps so the project builds without the USB drive."""
    if not os.path.exists(version_json(MC_HOME)):
        print('SYNC_FAILED: 找不到 %s（整合包所在的盘插上了吗？）' % version_json(MC_HOME))
        sys.exit(2)
    src_lib = os.path.join(MC_HOME, 'libraries')
    dst_lib = os.path.join(DEPS, 'libraries')
    copied = skipped = 0
    for rel in lib_paths(MC_HOME) + [CLIENT_REL.replace('\\', '/'), NEOFORGE_REL.replace('\\', '/')]:
        src = os.path.join(src_lib, rel.replace('/', os.sep))
        if not os.path.exists(src):
            skipped += 1
            continue
        dst = os.path.join(dst_lib, rel.replace('/', os.sep))
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        if not os.path.exists(dst) or os.path.getsize(dst) != os.path.getsize(src):
            shutil.copy2(src, dst)
            copied += 1
    os.makedirs(os.path.dirname(version_json(DEPS)), exist_ok=True)
    shutil.copy2(version_json(MC_HOME), version_json(DEPS))
    total = sum(os.path.getsize(os.path.join(r, f)) for r, _, fs in os.walk(dst_lib) for f in fs)
    print('SYNC_OK: 新增/更新 %d 个 jar，缺失跳过 %d 个，缓存共 %.1f MB' % (copied, skipped, total / 1048576.0))
    print('SYNC_DEPS=%s' % DEPS)


def pick_root():
    """Live instance when the drive is present, frozen cache otherwise."""
    if DEPS_ONLY:
        return DEPS, 'forced (.deps)'
    if os.path.exists(version_json(MC_HOME)):
        return MC_HOME, 'live (%s)' % MC_HOME[:2]
    if os.path.exists(version_json(DEPS)):
        return DEPS, 'cache (.deps)'
    print('NO_CLASSPATH: 找不到整合包实例，且没有 .deps 缓存。插上盘跑一次 --sync-deps')
    sys.exit(2)


def classpath(root):
    lib = os.path.join(root, 'libraries')
    cp = [os.path.join(lib, CLIENT_REL), os.path.join(lib, NEOFORGE_REL)]
    for rel in lib_paths(root):
        p = os.path.join(lib, rel.replace('/', os.sep))
        if os.path.exists(p):
            cp.append(p)
    seen = set()
    out = []
    for p in cp:
        k = p.lower()
        if k in seen or not os.path.exists(p):
            continue
        seen.add(k)
        out.append(p)
    return out


def read_version():
    toml = os.path.join(ROOT, 'src', 'main', 'resources', 'META-INF', 'neoforge.mods.toml')
    with open(toml, encoding='utf-8-sig') as f:
        txt = f.read()
    m = re.search(r'version\s*=\s*"([^"]+)"', txt)
    return m.group(1) if m else '0.0.0'


def main():
    if SYNC_DEPS:
        sync_deps()
        if '--sync-only' in ARGS:
            return
    root, why = pick_root()
    cp = classpath(root)
    print('mc home:', MC_HOME)
    print('version id:', VERSION_ID)
    print('classpath root:', root, '·', why)
    print('classpath jars:', len(cp))
    for p in (os.path.join(root, 'libraries', CLIENT_REL), os.path.join(root, 'libraries', NEOFORGE_REL)):
        if not os.path.exists(p):
            print('MISSING:', p)
            sys.exit(2)
    cand = [JAVAC]
    jh = os.environ.get('JAVA_HOME', '')
    if jh:
        cand.append(os.path.join(jh, 'bin', 'javac.exe' if os.name == 'nt' else 'javac'))
    cand.append(shutil.which('javac') or '')
    javac = next((c for c in cand if c and os.path.exists(c)), '')
    if not javac:
        print('NO_JAVAC: 既没有 %s，PATH 里也没有 javac' % JAVAC)
        sys.exit(2)
    src_root = os.path.join(ROOT, 'src', 'main', 'java')
    sources = []
    for r, d, files in os.walk(src_root):
        for f in files:
            if f.endswith('.java'):
                sources.append(os.path.join(r, f))
    sources.sort()
    print('sources:', len(sources))
    classes = os.path.join(ROOT, 'build', 'classes')
    if os.path.exists(classes):
        shutil.rmtree(classes)
    os.makedirs(classes)
    argfile = os.path.join(ROOT, 'build', 'javac.args')
    os.makedirs(os.path.dirname(argfile), exist_ok=True)

    def sl(p):
        return p.replace('\\', '/')

    with open(argfile, 'w', encoding='utf-8') as f:
        f.write('-classpath\n"' + ';'.join(sl(p) for p in cp) + '"\n')
        f.write('-d\n"' + sl(classes) + '"\n')
        f.write('--release\n21\n')
        f.write('-proc:none\n-nowarn\n-encoding\nUTF-8\n')
        f.write('-Xlint:-options\n')
        f.write('-sourcepath\n"' + sl(src_root) + '"\n')
        for s in sources:
            f.write('"' + sl(s) + '"\n')
    r = subprocess.run([javac, '@' + argfile], capture_output=True, text=True, encoding='utf-8', errors='replace')
    print('JAVAC_EXIT=', r.returncode)
    so = (r.stdout or '') + ('\nSTDERR:\n' + (r.stderr or '') if r.stderr else '')
    with open(os.path.join(ROOT, 'build', 'javac.log'), 'w', encoding='utf-8') as f:
        f.write(so)
    if so.strip():
        print(so.encode('ascii', 'replace').decode('ascii')[:8000])
    if r.returncode != 0:
        sys.exit(1)
    res = os.path.join(ROOT, 'src', 'main', 'resources')
    for r2, d2, files in os.walk(res):
        for f in files:
            src = os.path.join(r2, f)
            dst = os.path.join(classes, os.path.relpath(src, res))
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            shutil.copy2(src, dst)
    ver = read_version()
    dist = os.path.join(ROOT, 'dist')
    os.makedirs(dist, exist_ok=True)
    jar_path = os.path.join(dist, 'f4hud-%s.jar' % ver)
    entries = []
    for r2, d2, files in os.walk(classes):
        for f in files:
            p = os.path.join(r2, f)
            entries.append((os.path.relpath(p, classes).replace(os.sep, '/'), p))
    entries.sort()
    with zipfile.ZipFile(jar_path, 'w', zipfile.ZIP_DEFLATED) as z:
        manifest = 'Manifest-Version: 1.0\r\n\r\n'
        z.writestr('META-INF/MANIFEST.MF', manifest.encode('utf-8'))
        for name, p in entries:
            if name == TOML_ENTRY:
                # FML 的 TOML 解析器不认 UTF-8 BOM，会报
                # "File mods\\xxx.jar is not a valid mod file"，所以这里强制去 BOM。
                with open(p, 'rb') as fh:
                    raw = fh.read()
                z.writestr(name, raw.decode('utf-8-sig').encode('utf-8'))
            else:
                z.write(p, name)
    print('JAR_WRITTEN=%s size=%d entries=%d' % (jar_path, os.path.getsize(jar_path), len(entries)))
    with zipfile.ZipFile(jar_path) as z:
        head = z.read(TOML_ENTRY)[:16]
    print('TOML_HEAD=%r bom=%s' % (head, head.startswith(b'\xef\xbb\xbf')))
    if head.startswith(b'\xef\xbb\xbf'):
        print('ERROR: neoforge.mods.toml 仍带 BOM，FML 会拒绝加载')
        sys.exit(1)


main()
