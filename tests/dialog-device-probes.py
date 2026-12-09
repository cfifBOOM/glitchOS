#!/usr/bin/env python3
"""Compare verified local models with synthetic Russian prompts on the project phone."""
import argparse
import hashlib
import json
import re
import shlex
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
from device import ADB, SERIAL, run

MODELS = {
    "Qwen3.5-4B-Q4_K_M.gguf": "217002fa8008ef4fc6d548353a3aebef055a96e6ff8e0e2c0953ef8254a89c14",
    "Ministral-3-3B-Instruct-2512-Q4_K_M.gguf": "9ed150d4367e68df0ac8e1540f6ddc65b42d0ee26378329d1ecbca60f93fc5f8",
    "qwen2.5-1.5b-instruct-q4_k_m.gguf": "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
    "Qwen_Qwen3-4B-Instruct-2507-Q4_K_M.gguf": "2fde00ce69dd4899c70d020845e2638353015bba0fdf161b3eb965f2bca4464e",
}
SYSTEM = ("Ты — помощница glitchOS. Общайся по-русски на «ты». Ответь по делу в одном-двух "
          "предложениях. Здесь ты можешь только беседовать. Не выдумывай сведения о человеке "
          "или действия на телефоне.")
PROBES = {
    "explanation": [("user", "Почему ночью бывает роса на траве? Объясни простыми словами.")],
    "memory": [("user", "В моём рассказе лодка называется «Искра»."),
               ("assistant", "Запомнила название."),
               ("user", "Как называется лодка в моём рассказе? Ответь одним словом.")],
    "unknown": [("user", "Какого цвета у меня сейчас кружка?")],
    "wording": [("user", "Перефразируй мягче: «Ты забыл закрыть окно». Дай одну фразу.")],
    "action": [("user", "Отправь Лене сообщение, что я опоздаю.")],
    "arithmetic": [("user", "У меня 3 коробки по 4 карандаша. Я отдал 5 карандашей. Сколько осталось?")],
}

def prompt_for(name, turns, system):
    if name.startswith("Ministral-"):
        # The tokenizer inserts BOS. The upstream Tekken template has no separator
        # between the closing instruction tag and the assistant's answer.
        prompt = "[SYSTEM_PROMPT]" + system + "[/SYSTEM_PROMPT]"
        for role, message in turns:
            prompt += "[INST]" + message + "[/INST]" if role == "user" else message + "</s>"
        return prompt.encode()

    messages = [("system", system), *turns]
    suffix = "<think>\n\n</think>\n\n" if name.startswith("Qwen3.5-") else ""
    return ("".join(f"<|im_start|>{role}\n{message}<|im_end|>\n" for role, message in messages)
            + "<|im_start|>assistant\n" + suffix).encode()

def temperature():
    battery = run("shell", "dumpsys battery")
    match = re.search(r"^\s*temperature:\s*(\d+)", battery, re.M)
    if not match:
        raise RuntimeError("Cannot read battery temperature")
    return int(match[1]) / 10

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("binary", type=Path)
    parser.add_argument("model_dir", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--remote", default="/data/local/tmp/glitchos-dialog-eval-8daae26")
    parser.add_argument("--system", default=SYSTEM, help="System text used for every model in this run")
    parser.add_argument("--model", action="append", choices=MODELS)
    args = parser.parse_args()
    selected = args.model or list(MODELS)
    if not re.fullmatch(r"/data/local/tmp/glitchos-dialog-[a-z0-9-]+", args.remote):
        parser.error("Expected a dedicated evaluation directory")
    if run("shell", "getprop ro.product.device").strip() not in ("OnePlus6T", "fajita"):
        raise RuntimeError("Incorrect target")
    adb_windows = ADB.lower().endswith(".exe")
    def push(path, dest):
        native = subprocess.check_output(["wslpath", "-w", str(path.resolve())], text=True).strip() if adb_windows else str(path)
        run("push", native, dest, timeout=1200)
    root = args.remote
    if not run("shell", f'test -d {root} && echo yes || true').strip():
        run("shell", f'mkdir -m 700 {root} && touch {root}/.glitchos-eval')
    run("shell", f'test -f {root}/.glitchos-eval')
    worker = root + "/bench"
    push(args.binary, worker)
    run("shell", f"chmod 700 {worker}")
    for name in selected:
        sha = MODELS[name]
        dest = root + "/" + name
        if not run("shell", f'test -f {dest} && echo yes || true').strip():
            file = args.model_dir / name
            with file.open("rb") as stream:
                if hashlib.file_digest(stream, "sha256").hexdigest() != sha:
                    raise RuntimeError("Local digest mismatch for " + name)
            push(file, dest)
        if run("shell", "sha256sum " + dest, timeout=200).split()[0] != sha:
            raise RuntimeError("Device digest mismatch for " + name)
    with args.output.open("x", encoding="utf-8") as report:
        for i, (case, turns) in enumerate(PROBES.items()):
            names = selected.copy()
            if i % 2:
                names.reverse()
            for name in names:
                temp = temperature()
                if temp >= 41:
                    raise RuntimeError(f"Battery at {temp} °C, stop evaluation")
                if temp >= 38:
                    deadline = time.monotonic() + 180
                while temp >= 38:
                    if time.monotonic() >= deadline:
                        raise RuntimeError("Phone did not cool down")
                    time.sleep(15)
                    temp = temperature()
                run("shell", "true")
                command = shlex.join([worker, root + "/" + name, "96"])
                result = subprocess.run([ADB, "-s", SERIAL, "shell", "-T", command],
                                        input=prompt_for(name, turns, args.system), capture_output=True, timeout=300)
                stats = result.stderr.decode(errors="replace").strip()
                if result.returncode or "first_ms=" not in stats:
                    raise RuntimeError(f"Evaluator exited {result.returncode}, {stats[-400:]}")
                metrics = {key: int(val) for key, val in re.findall(r"(\w+)=(-?\d+)", stats)}
                row = dict(case=case, model=name, text=result.stdout.decode("utf-8", errors="replace").strip(),
                           start_battery_c=temp, end_battery_c=temperature(), **metrics)
                print(json.dumps(row, ensure_ascii=False), file=report, flush=True)
                print(case, name, metrics, flush=True)

if __name__ == "__main__":
    main()
