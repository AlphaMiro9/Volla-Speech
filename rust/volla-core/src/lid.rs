//! Spoken language identification with tinylid.
//!
//! tinylid ships as a self-contained WebAssembly module (no imports) plus its weights (`tinylid.bin`). It runs here
//! through wasmi, a pure-Rust interpreter, so the APK carries no JIT and no extra native code. Identification is
//! only needed a handful of times per dictation (after 1, 2, 5, ... seconds of speech) and runs on its own thread,
//! off the recognition path.

use wasmi::{Config, Engine, Instance, Linker, Memory, Module, Store, TypedFunc};

/// One identified language with its probability.
#[derive(Clone, Debug, PartialEq)]
pub struct Guess {
    pub lang: String,
    pub p: f32,
}

pub struct Lid {
    store: Store<()>,
    memory: Memory,
    alloc: TypedFunc<i32, i32>,
    dealloc: TypedFunc<(i32, i32), ()>,
    predict: TypedFunc<(i32, i32, i32, i32, i32, i32), i32>,
    handle: i32,
    langs: Vec<String>,
}

#[derive(Debug)]
pub struct LidError(pub String);

impl std::fmt::Display for LidError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "tinylid: {}", self.0)
    }
}

impl std::error::Error for LidError {}

impl From<wasmi::Error> for LidError {
    fn from(e: wasmi::Error) -> Self {
        LidError(e.to_string())
    }
}

impl Lid {
    /// Instantiates the module and loads the weights (uncompressed `tinylid.bin`).
    pub fn load(wasm: &[u8], model: &[u8]) -> Result<Lid, LidError> {
        let mut config = Config::default();
        config.wasm_simd(true);
        let engine = Engine::new(&config);
        let module = Module::new(&engine, wasm)?;
        let mut store = Store::new(&engine, ());
        let instance: Instance = Linker::<()>::new(&engine).instantiate_and_start(&mut store, &module)?;
        let memory = instance.get_memory(&store, "memory").ok_or_else(|| LidError("no memory export".into()))?;
        let alloc = instance.get_typed_func::<i32, i32>(&store, "tinylid_alloc")?;
        let dealloc = instance.get_typed_func::<(i32, i32), ()>(&store, "tinylid_dealloc")?;
        let load = instance.get_typed_func::<(i32, i32), i32>(&store, "tinylid_load")?;
        let num = instance.get_typed_func::<i32, i32>(&store, "tinylid_num_languages")?;
        let language = instance.get_typed_func::<(i32, i32), i32>(&store, "tinylid_language")?;
        let predict = instance.get_typed_func::<(i32, i32, i32, i32, i32, i32), i32>(&store, "tinylid_predict")?;

        let len = i32::try_from(model.len()).map_err(|_| LidError("model too large".into()))?;
        let p = alloc.call(&mut store, len)?;
        memory.write(&mut store, p as u32 as usize, model).map_err(|e| LidError(e.to_string()))?;
        let handle = load.call(&mut store, (p, len))?;
        dealloc.call(&mut store, (p, len))?;
        if handle == 0 {
            return Err(LidError("model rejected".into()));
        }
        let n = num.call(&mut store, handle)?;
        let mut langs = Vec::with_capacity(n.max(0) as usize);
        for i in 0..n {
            let at = language.call(&mut store, (handle, i))? as u32 as usize;
            let mut name = [0u8; 16];
            memory.read(&store, at, &mut name).map_err(|e| LidError(e.to_string()))?;
            let end = name.iter().position(|&b| b == 0).unwrap_or(name.len());
            langs.push(String::from_utf8_lossy(&name[..end]).into_owned());
        }
        Ok(Lid { store, memory, alloc, dealloc, predict, handle, langs })
    }

    /// The languages tinylid knows, in its order (codes such as `"de"`, and `"other"`).
    pub fn langs(&self) -> &[String] {
        &self.langs
    }

    /// Probabilities of every language for a 16 kHz clip (best first).
    pub fn predict(&mut self, x: &[f32]) -> Result<Vec<Guess>, LidError> {
        let n = self.langs.len();
        let bytes: Vec<u8> = x.iter().flat_map(|v| v.to_le_bytes()).collect();
        let a_len = bytes.len() as i32;
        let o_len = (n * 4) as i32;
        let a = self.alloc.call(&mut self.store, a_len)?;
        let o = self.alloc.call(&mut self.store, o_len)?;
        let result = (|| {
            self.memory.write(&mut self.store, a as u32 as usize, &bytes).map_err(|e| LidError(e.to_string()))?;
            let rc = self.predict.call(&mut self.store, (self.handle, a, x.len() as i32, 16_000, 0, o))?;
            if rc != 0 {
                return Err(LidError(format!("predict returned {rc}")));
            }
            let mut out = vec![0u8; n * 4];
            self.memory.read(&self.store, o as u32 as usize, &mut out).map_err(|e| LidError(e.to_string()))?;
            Ok(out)
        })();
        self.dealloc.call(&mut self.store, (a, a_len))?;
        self.dealloc.call(&mut self.store, (o, o_len))?;
        let out = result?;
        let mut guesses: Vec<Guess> = out
            .as_chunks::<4>()
            .0
            .iter()
            .zip(&self.langs)
            .map(|(b, l)| Guess { lang: l.clone(), p: f32::from_le_bytes(*b) })
            .collect();
        guesses.sort_by(|a, b| b.p.total_cmp(&a.p));
        Ok(guesses)
    }
}

/// When to ask tinylid (seconds of speech heard, pauses not counted) and how sure its top language must be to count.
/// Later checks hear more and can still correct an earlier verdict. Clips stay short: tinylid is interpreted.
pub const CHECKPOINTS: [(f32, f32); 3] = [(1.0, 0.85), (2.0, 0.75), (4.0, 0.6)];

#[cfg(test)]
mod tests {
    use super::*;

    /// Runs against the real module when `VOLLA_TINYLID_WASM` (and optionally `VOLLA_TINYLID_BIN`) point at it.
    #[test]
    fn real_module() {
        let Ok(wasm_path) = std::env::var("VOLLA_TINYLID_WASM") else { return };
        let wasm = std::fs::read(wasm_path).unwrap();
        let mut config = Config::default();
        config.wasm_simd(true);
        let engine = Engine::new(&config);
        let module = Module::new(&engine, &wasm[..]).expect("module compiles in wasmi");
        for e in module.exports() {
            println!("export {} {:?}", e.name(), e.ty());
        }
        let Ok(bin_path) = std::env::var("VOLLA_TINYLID_BIN") else { return };
        let mut lid = Lid::load(&wasm, &std::fs::read(bin_path).unwrap()).unwrap();
        println!("{} languages", lid.langs().len());
        let t = std::time::Instant::now();
        let x: Vec<f32> = (0..32000).map(|i| ((i as f32) * 0.05).sin() * 0.1).collect();
        let g = lid.predict(&x).unwrap();
        println!("top {:?} in {:?}", &g[..3], t.elapsed());
    }
}
