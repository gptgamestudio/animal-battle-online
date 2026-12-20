import js from "@eslint/js";
import tseslint from "typescript-eslint";

export default tseslint.config(
  js.configs.recommended,
  ...tseslint.configs.recommended,
  {
    ignores: ["lib/**", "node_modules/**"],
  },
  {
    files: ["src/**/*.ts", "test/**/*.ts"],
    rules: {
      "@typescript-eslint/no-explicit-any": "off",
      "@typescript-eslint/no-unused-vars": [
        "error",
        {
          argsIgnorePattern: "^_",
          varsIgnorePattern: "^_",
        },
      ],
      "no-restricted-syntax": [
        "error",
        {
          selector:
            "CallExpression[callee.name='getFirestore'][arguments.length<2]",
          message:
            "Do not call getFirestore() without DB_ID. Use getDb() from config/firebase.ts.",
        },
      ],
    },
  },
  {
    files: ["src/config/firebase.ts"],
    rules: {
      "no-restricted-syntax": "off",
    },
  }
);
