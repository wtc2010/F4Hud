#!/usr/bin/env python3
# -*- coding: utf-8 -*-
r"""离线构建 F4Hud：不依赖 maven.neoforged.net，直接拿本机 Minecraft/NeoForge
jar 当 classpath 用 javac 编译并打包。

用法： python build_offline.py [--libs <libraries目录>] [--jdk <jdk根目录>] [--out <输出jar>]
默认 libraries 用 --libs 指定
默认 jdk       = <workspace>\jdk21\jdk-21.0.13.0.2+1
默认输出       = dist\f4hud-<mod_version>-offline.jar
"""
import argparse, json, os, re, shutil, subprocess, sys, zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
WS = os.path.dirname(HERE)


def read_props(path):
    d = {}
    for line in open(path, encoding='utf-8'):
        line = line.strip()
        if not line or line.startswith('#') or '=' not in line:
            continue
        k, v = line.split('=', 1)
        d[k.strip()] = v.strip()
    return d


def find_jar(root, prefix):
    """在 root 下找文件名以 prefix 开头的最新版本 jar（按目录名排序）。"""
    hits = []
    for dirpath, _, files in os.walk(root):
        for f in files:
            if f.startswith(prefix) and f.endswith('.jar'):
                hits.append(os.path.join(dirpath, f))
    if not hits:
        raise SystemExit('未找到 %s*.jar（搜索 %s）' % (prefix, root))
    hits.sort()
    return hits[-1]


def collect_jars(root, filt=None):
    out = []
    for dirpath, _, files in os.walk(root):
        for f in files:
            if not f.endswith('.jar'):
                continue
            p = os.path.join(dirpath, f)
            if filt is None or filt(p):
                out.append(p)
    out.sort()
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--libs', default=r'E:\0\我的世界重度机械症整合包\.minecraft\libraries')
    ap.add_argument('--jdk', default=os.path.join(WS, 'jdk21', 'jdk-21.0.13.0.2+1'))
    ap.add_argument('--out', default='')
    a = ap.parse_args()

    props = read_props(os.path.join(HERE, 'gradle.properties'))
    mcver = props['minecraft_version']
    neover = props['neo_version']
    modver = props['mod_version']

    javac = os.path.join(a.jdk, 'bin', 'javac.exe')
    jar_tool = os.path.join(a.jdk, 'bin', 'jar.exe')
    for exe in (javac, jar_tool):
        if not os.path.isfile(exe):
            raise SystemExit('缺少 JDK 工具：' + exe)

    mcroot = os.path.join(a.libs, 'net', 'minecraft', 'client')
    mcdirs = [d for d in sorted(os.listdir(mcroot)) if d.startswith(mcver + '-')] if os.path.isdir(mcroot) else []
    if not mcdirs:
        raise SystemExit('libraries 下找不到 Minecraft %s 的 client jar' % mcver)
    mcdir = os.path.join(mcroot, mcdirs[-1])
    srg = [f for f in os.listdir(mcdir) if f.endswith('-srg.jar')]
    if not srg:
        raise SystemExit('缺少 %s 的 -srg.jar（编译用官方名映射）' % mcver)
    mcjar = os.path.join(mcdir, srg[0])

    neoroot = os.path.join(a.libs, 'net', 'neoforged')
    nfjar = find_jar(neoroot, 'neoforge-%s-universal' % neover)

    cp = [mcjar, nfjar]
    def keep(p):
        b = os.path.basename(p)
        if b.startswith('neoforge-'):
            return False          # 其他 NeoForge 版本，统一用 nfjar
        if b.startswith('minecraft-client-patched'):
            return False          # 别的 MC 版本的类，会冲突
        if '-10.0.' in b:
            return False          # 给 21.11/26.x 的 loader，API 与 21.1 不同
        return True
    cp += collect_jars(neoroot, keep)
    for sub in ('org/joml', 'org/slf4j', 'org/lwjgl', 'com/google', 'com/mojang', 'it/unimi', 'org/apache'):
        d = os.path.join(a.libs, *sub.split('/'))
        if os.path.isdir(d):
            cp += collect_jars(d)
    cp = list(dict.fromkeys(cp))  # 去重且保序

    src = os.path.join(HERE, 'src', 'main', 'java')
    res = os.path.join(HERE, 'src', 'main', 'resources')
    classes = os.path.join(HERE, 'build', 'offline-classes')
    shutil.rmtree(classes, ignore_errors=True)
    os.makedirs(classes, exist_ok=True)

    sources = []
    for dirpath, _, files in os.walk(src):
        sources += [os.path.join(dirpath, f) for f in files if f.endswith('.java')]
    if not sources:
        raise SystemExit('src/main/java 下没有 .java')

    argfile = os.path.join(HERE, 'build', 'javac.args')
    os.makedirs(os.path.dirname(argfile), exist_ok=True)
    def q(p):
        return '"' + p.replace('\\', '/') + '"'
    with open(argfile, 'w', encoding='utf-8') as fh:
        fh.write('\n'.join(['-encoding', 'UTF-8', '-nowarn', '-proc:none', '-d', q(classes), '-cp', q(';'.join(cp))] + [q(s) for s in sorted(sources)]))
    print('javac %d 个源文件，classpath %d 项' % (len(sources), len(cp)))
    r = subprocess.run([javac, '@' + argfile], capture_output=True, text=True, encoding='utf-8', errors='replace')
    logpath = os.path.join(HERE, 'build', 'javac.log')
    with open(logpath, 'w', encoding='utf-8', errors='replace') as fh:
        fh.write((r.stdout or '') + '\n' + (r.stderr or ''))
    if r.returncode != 0:
        print('compile FAILED exit=%d, log=%s' % (r.returncode, logpath))
        raise SystemExit(1)
    print('compile OK, log=%s' % logpath)

    # 打包：classes + resources
    outjar = a.out or os.path.join(HERE, 'dist', 'f4hud-%s-offline.jar' % modver)
    os.makedirs(os.path.dirname(outjar), exist_ok=True)
    if os.path.exists(outjar):
        os.remove(outjar)
    with zipfile.ZipFile(outjar, 'w', zipfile.ZIP_DEFLATED) as z:
        for dirpath, _, files in os.walk(classes):
            for f in files:
                p = os.path.join(dirpath, f)
                z.write(p, os.path.relpath(p, classes).replace('\\', '/'))
        for dirpath, _, files in os.walk(res):
            for f in files:
                p = os.path.join(dirpath, f)
                rel = os.path.relpath(p, res).replace('\\', '/')
                if rel == 'META-INF/neoforge.mods.toml':
                    # gradle 会用 gradle.properties 里的 mod_version 覆盖；
                    # 这里做同样的事，避免 jar 里写死旧版本号
                    txt = open(p, encoding='utf-8').read()
                    txt = re.sub(r'version="[^"]*"', 'version="%s"' % modver, txt, count=1)
                    z.writestr(rel, txt)
                else:
                    z.write(p, rel)
        z.writestr('META-INF/MANIFEST.MF', 'Manifest-Version: 1.0\r\n'
                   'Implementation-Title: %s\r\nImplementation-Version: %s\r\n\r\n'
                   % (props.get('mod_name', 'F4Hud'), modver))
    print('OK -> %s (%d bytes)' % (outjar, os.path.getsize(outjar)))
    with zipfile.ZipFile(outjar) as z:
        print('entris: %d' % len(z.namelist()))
    return 0


if __name__ == '__main__':
    sys.exit(main())
