#!/usr/bin/env python3
"""Testa a matematica do olhar e da inclinacao. Nao precisa do chiaki nem do Quest."""
import argparse, os, subprocess
from pathlib import Path

root = Path(__file__).resolve().parents[1]
p = argparse.ArgumentParser(description=__doc__)
p.add_argument('--java', default='java')
p.add_argument('--compiler-classpath', required=True)
p.add_argument('--stdlib', required=True)
p.add_argument('--work-dir', required=True, type=Path)
a = p.parse_args()
work = a.work_dir.resolve()
work.mkdir(parents=True, exist_ok=True)
jar = work / 'motion-tests.jar'
sources = [
    root / 'app/src/main/java/io/github/gblandro/p5m/MapeamentoDeMovimento.kt',
    root / 'app/src/main/java/io/github/gblandro/p5m/MapeamentoDeVolante.kt',
    root / 'app/src/main/java/io/github/gblandro/p5m/MapeamentoDeMira.kt',
    *sorted((root / 'tools/motion').glob('*.kt')),
]
subprocess.run([a.java, '-cp', a.compiler_classpath, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                '-nowarn', '-no-stdlib', '-no-reflect', '-classpath', a.stdlib, '-d', str(jar),
                *map(str, sources)], check=True)
subprocess.run([a.java, '-cp', os.pathsep.join([str(jar), a.stdlib]),
                'io.github.gblandro.p5m.RegressionKt'], check=True)
