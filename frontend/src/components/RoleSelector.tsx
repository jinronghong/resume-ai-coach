import { PRESET_ROLES } from '../lib/api';

interface RoleSelectorProps {
  value: string;
  onChange: (role: string) => void;
  disabled?: boolean;
}

export function RoleSelector({ value, onChange, disabled = false }: RoleSelectorProps) {
  const isPreset = PRESET_ROLES.some((preset) => preset.value === value);
  const customValue = isPreset ? '' : value;

  return (
    <div className="space-y-2">
      <div className="grid grid-cols-2 gap-2">
        {PRESET_ROLES.map((preset) => {
          const active = value === preset.value;
          return (
            <button
              key={preset.value}
              type="button"
              disabled={disabled}
              onClick={() => onChange(preset.value)}
              className={`flex flex-col items-start gap-1.5 rounded-lg border px-2.5 py-2 text-left transition-colors disabled:cursor-not-allowed disabled:opacity-60 ${
                active
                  ? 'border-brand bg-brand-soft text-brand'
                  : 'border-line bg-white text-muted hover:border-brand-border hover:text-ink'
              }`}
            >
              <span className="text-xs font-medium leading-5">{preset.label}</span>
              {preset.hasKb && (
                <span className="inline-flex rounded bg-emerald-50 px-1.5 py-0.5 text-[10px] font-normal leading-none text-emerald-700">
                  含面经库
                </span>
              )}
            </button>
          );
        })}
      </div>
      <input
        type="text"
        value={customValue}
        maxLength={64}
        disabled={disabled}
        onChange={(e) => onChange(e.target.value)}
        placeholder="或输入任意岗位，如：财务分析、人力资源、嵌入式..."
        className="input-field text-xs"
      />
    </div>
  );
}
