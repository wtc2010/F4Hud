
# -*- coding: utf-8 -*-
"""F4Hud build script: compile with javac against the F4 mod-test instance classpath, package a mod jar."""
import json, os, re, shutil, subprocess, sys, zipfile

ROOT = os.path.dirname(os.path.abspath(__file__))
MC_HOME = r'G:\0\我的世界重度机械症整合包\.minecraft'
VERSION_ID = 'F4模组测试'
JDK = r'C:\Users\seewo\Doubao\chats\2026-10-23\new-chat-1\jdk21\jdk-21.0.13+9'
JAVAC = os.path.join(JDK, 'bin', 'javac.exe')
LIB = os.path.join(MC_HOME, 'libraries')

CLIENT_JAR = os.path.join(LIB, r'net\minecraft\client\1.21.1-20240808.144430\client-1.21.1-20240808.144430-srg.jar')
NEOFORGE_JAR = os.path.join(LIB, r'net\neoforged\neoforge\21.1.265\neoforge-21.1.265-universal.jar')

def classpath():
    cp = [CLIENT_JAR, NEOFORGE_JAR]
    vj = os.path.join(MC_HOME, 'versions', VERSION_ID, VERSION_ID + '.json')
    with open(vj, encoding='utf-8') as f:
        data = json.load(f)
    for lib in data.get('libraries', []):
        path = (lib.get('downloads') or {}).get('artifact', {}).get('path')
        if not path:
            continue
        p = os.path.join(LIB, path.replace('/', os.sep))
        if os.path.exists(p):
            cp.append(p)
    # dedupe preserving order
    seen = set(); out = []
    for p in cp:
        k = p.lower()
        if k in seen:
            continue
        seen.add(k); out.append(p)
    return out

def read_version():
    toml = os.path.join(ROOT, 'src', 'main', 'resources', 'META-INF', 'neoforge.mods.toml')
    with open(toml, encoding='utf-8') as f:
        txt = f.read()
    m = re.search(r'version\s*=\s*"([^"]+)"', txt)
    return m.group(1) if m else '0.0.0'

def main():
    cp = classpath()
    print('classpath jars:', len(cp))
    for p in (CLIENT_JAR, NEOFORGE_JAR):
        if not os.path.exists(p):
            print('MISSING:', p); sys.exit(2)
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
    r = subprocess.run([JAVAC, '@' + argfile], capture_output=True, text=True, encoding='utf-8', errors='replace')
    print('JAVAC_EXIT=', r.returncode)
    so = (r.stdout or '') + ('\nSTDERR:\n' + (r.stderr or '') if r.stderr else '')
    with open(os.path.join(ROOT, 'build', 'javac.log'), 'w', encoding='utf-8') as f:
        f.write(so)
    if so.strip():
        print(so.encode('ascii', 'replace').decode('ascii')[:8000])
    if r.returncode != 0:
        sys.exit(1)
    # copy resources
    res = os.path.join(ROOT, 'src', 'main', 'resources')
    for r2, d2, files in os.walk(res):
        for f in files:
            src = os.path.join(r2, f)
            dst = os.path.join(classes, os.path.relpath(src, res))
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            shutil.copy2(src, dst)
    # package jar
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
            z.write(p, name)
    print('JAR_WRITTEN=%s size=%d entries=%d' % (jar_path, os.path.getsize(jar_path), len(entries)))
    # dump class sizes
    for name, p in entries:
        if name.endswith('.class'):
            print('  class %-60s %6d' % (name, os.path.getsize(p)))

main()
