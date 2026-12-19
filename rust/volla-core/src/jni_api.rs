//! JNI surface for `app.vollaspeech.engine.NativeEngine` (a Kotlin `object` with `@JvmStatic external` functions).
//!
//! Data crosses as JSON strings (configs in, snapshots out) and `short[]` PCM; sessions are opaque `long` handles
//! that the Kotlin side owns and releases exactly once (`nativeFinish` or `nativeCancel`, `nativeFileRelease`).

use jni::EnvUnowned;
use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JClass, JShortArray, JString};
use jni::sys::{jfloat, jint, jlong};

use crate::engine::{self, Config, LiveSession};
use crate::file::FileSession;
use crate::{audio, install};

#[derive(Debug)]
struct Error(String);

impl std::fmt::Display for Error {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.0)
    }
}

impl std::error::Error for Error {}

impl From<jni::errors::Error> for Error {
    fn from(e: jni::errors::Error) -> Self {
        Error(e.to_string())
    }
}

impl From<String> for Error {
    fn from(e: String) -> Self {
        Error(e)
    }
}

fn config(env: &jni::Env, json: &JString) -> Result<Config, Error> {
    let s = json.try_to_string(env)?;
    serde_json::from_str(&s).map_err(|e| Error(format!("config: {e}")))
}

/// # Safety
/// `handle` came from `nativeStart` and was not released yet.
unsafe fn session<'a>(handle: jlong) -> &'a mut LiveSession {
    unsafe { &mut *(handle as *mut LiveSession) }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeInit<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
) {
    env.with_env(|_| -> Result<(), Error> {
        crate::init_logging();
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Verifies and decompresses a downloaded file. Returns "" on success, else the reason.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeInstall<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    gz: JString<'l>,
    out: JString<'l>,
    sha1: JString<'l>,
    size: jlong,
) -> JString<'l> {
    env.with_env(|env| -> Result<JString<'l>, Error> {
        let gz = gz.try_to_string(env)?;
        let out = out.try_to_string(env)?;
        let sha1 = sha1.try_to_string(env)?;
        let r = install::install(gz.as_ref(), out.as_ref(), &sha1, size.max(0) as u64);
        let msg = r.err().map(|e| e.to_string()).unwrap_or_default();
        Ok(JString::from_str(env, msg)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// The language codes of a recognizer file, as a JSON array (loads it into the warm cache).
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeModelLangs<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    asr: JString<'l>,
    vad: JString<'l>,
) -> JString<'l> {
    env.with_env(|env| -> Result<JString<'l>, Error> {
        let langs = engine::model_langs(&asr.try_to_string(env)?, &vad.try_to_string(env)?)?;
        Ok(JString::from_str(env, serde_json::to_string(&langs).unwrap_or_default())?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Warms the models a session with this config starts with. Blocking: call off the main thread.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativePreload<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    cfg: JString<'l>,
) {
    env.with_env(|env| -> Result<(), Error> {
        let cfg = config(env, &cfg)?;
        if let Err(e) = engine::preload(&cfg) {
            log::warn!("preload: {e}");
        }
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeTrim<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
) {
    env.with_env(|_| -> Result<(), Error> {
        engine::trim();
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Starts a session; returns its handle. Returns at once, the model loads in the background.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeStart<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    cfg: JString<'l>,
) -> jlong {
    env.with_env(|env| -> Result<jlong, Error> {
        let cfg = config(env, &cfg)?;
        Ok(Box::into_raw(Box::new(LiveSession::start(cfg))) as jlong)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Queues `len` samples of 16 kHz mono PCM; returns the chunk's level (0..1).
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativePush<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    handle: jlong,
    pcm: JShortArray<'l>,
    len: jint,
) -> jfloat {
    env.with_env(|env| -> Result<jfloat, Error> {
        let n = (len.max(0) as usize).min(pcm.len(env)?);
        let mut buf = vec![0i16; n];
        pcm.get_region(env, 0, &mut buf)?;
        let mut x = Vec::new();
        audio::pcm16_to_f32(&buf, &mut x);
        // SAFETY: the Kotlin owner only passes live handles.
        Ok(unsafe { session(handle) }.push(x))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// The session's snapshot as JSON if it changed since the last poll, else "".
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativePoll<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    handle: jlong,
) -> JString<'l> {
    env.with_env(|env| -> Result<JString<'l>, Error> {
        // SAFETY: the Kotlin owner only passes live handles.
        let s = unsafe { session(handle) }.poll();
        let json = s.map(|s| serde_json::to_string(&s).unwrap_or_default()).unwrap_or_default();
        Ok(JString::from_str(env, json)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Ends the session (decoding what is left) and releases it; returns the final snapshot as JSON. Blocking.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeFinish<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    handle: jlong,
) -> JString<'l> {
    env.with_env(|env| -> Result<JString<'l>, Error> {
        // SAFETY: the handle is live and released here, once.
        let s = unsafe { Box::from_raw(handle as *mut LiveSession) }.finish();
        Ok(JString::from_str(env, serde_json::to_string(&s).unwrap_or_default())?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Stops and releases the session without waiting.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeCancel<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    handle: jlong,
) {
    env.with_env(|_| -> Result<(), Error> {
        // SAFETY: the handle is live and released here, once.
        unsafe { Box::from_raw(handle as *mut LiveSession) }.cancel();
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// # Safety
/// `handle` came from `nativeFileStart` and was not released yet; one thread uses it.
unsafe fn file<'a>(handle: jlong) -> &'a mut FileSession {
    unsafe { &mut *(handle as *mut FileSession) }
}

/// Starts recognizing a recording; returns its handle.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeFileStart<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    cfg: JString<'l>,
) -> jlong {
    env.with_env(|env| -> Result<jlong, Error> {
        let cfg = config(env, &cfg)?;
        Ok(Box::into_raw(Box::new(FileSession::start(cfg))) as jlong)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Queues `len` interleaved samples. Blocks while the recognizer is far behind.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeFilePush<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    handle: jlong,
    pcm: JShortArray<'l>,
    len: jint,
    rate: jint,
    channels: jint,
) {
    env.with_env(|env| -> Result<(), Error> {
        let n = (len.max(0) as usize).min(pcm.len(env)?);
        let mut buf = vec![0i16; n];
        pcm.get_region(env, 0, &mut buf)?;
        // SAFETY: the Kotlin owner only passes live handles, from one thread at a time.
        unsafe { file(handle) }.push(&buf, rate.max(1) as usize, channels.max(1) as usize);
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// No more audio follows.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeFileEnd<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    handle: jlong,
) {
    env.with_env(|_| -> Result<(), Error> {
        // SAFETY: as above.
        unsafe { file(handle) }.end();
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// The next piece of text as JSON, or "" if none is ready within `wait_ms`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeFileNext<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    handle: jlong,
    wait_ms: jint,
) -> JString<'l> {
    env.with_env(|env| -> Result<JString<'l>, Error> {
        let wait = std::time::Duration::from_millis(wait_ms.max(0) as u64);
        // SAFETY: as above.
        let p = unsafe { file(handle) }.next(wait);
        let json = p.map(|p| serde_json::to_string(&p).unwrap_or_default()).unwrap_or_default();
        Ok(JString::from_str(env, json)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Stops and releases the session without waiting.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_vollaspeech_engine_NativeEngine_nativeFileRelease<'l>(
    mut env: EnvUnowned<'l>,
    _c: JClass<'l>,
    handle: jlong,
) {
    env.with_env(|_| -> Result<(), Error> {
        // SAFETY: the handle is live and released here, once.
        drop(unsafe { Box::from_raw(handle as *mut FileSession) });
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}
