from pathlib import Path
import yaml

PROMPTS_DIR = Path(__file__).resolve().parents[2] / "prompts"


class PromptManager:
    @staticmethod
    def load(name: str) -> dict:
        path = PROMPTS_DIR / f"{name}.yaml"
        if not path.exists():
            return {"system": "You are an expert English tutor. Always respond in valid JSON.", "user": "{input}"}
        with path.open("r", encoding="utf-8") as f:
            return yaml.safe_load(f) or {}

    @staticmethod
    def render(name: str, **kwargs) -> tuple[str, str]:
        tpl = PromptManager.load(name)
        system_prompt = tpl.get("system", "").format(**kwargs)
        user_prompt = tpl.get("user", "").format(**kwargs)
        return system_prompt, user_prompt
