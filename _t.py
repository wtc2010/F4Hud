# -*- coding: utf-8 -*-
import sys, io, os, runpy, traceback
sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding='utf-8', errors='replace')
os.environ['F4HUD_MC_HOME'] = r'C:\Users\Administrator\Documents\deepseek-harness\default-workspace\mc-local'
os.environ['F4HUD_VERSION_ID'] = 'F4\u6a21\u7ec4\u6d4b\u8bd5'
os.environ['F4HUD_JDK'] = r'C:\Users\Administrator\Documents\deepseek-harness\default-workspace\jdk21\jdk-21.0.13.0.2+1'
print('MC_HOME=', os.environ['F4HUD_MC_HOME'])
print('VID=', repr(os.environ['F4HUD_VERSION_ID']))
print('exists=', os.path.exists(os.path.join(os.environ['F4HUD_MC_HOME'],'versions',os.environ['F4HUD_VERSION_ID'],os.environ['F4HUD_VERSION_ID']+'.json')))
print('listing=', os.listdir(os.path.join(os.environ['F4HUD_MC_HOME'],'versions')))
sys.argv = ['build.py']
runpy.run_path('build.py', run_name='__main__')
