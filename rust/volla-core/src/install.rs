//! Installing a downloaded model: verify it is exactly the file pinned in the catalog, then decompress it.
//!
//! The catalog pins every file by its git blob id at a fixed tinyasr commit (`sha1("blob <size>\0" + bytes)`), so
//! integrity is checked against the repository itself without any separate checksum list.

use std::fs::{self, File};
use std::io::{self, BufReader, BufWriter, Read, Write};
use std::path::Path;

use sha1::{Digest, Sha1};

#[derive(Debug)]
pub enum InstallError {
    Io(io::Error),
    Size { expected: u64, actual: u64 },
    Hash { expected: String, actual: String },
}

impl std::fmt::Display for InstallError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            InstallError::Io(e) => write!(f, "io: {e}"),
            InstallError::Size { expected, actual } => write!(f, "size mismatch: expected {expected}, got {actual}"),
            InstallError::Hash { expected, actual } => {
                write!(f, "checksum mismatch: expected {expected}, got {actual}")
            }
        }
    }
}

impl std::error::Error for InstallError {}

impl From<io::Error> for InstallError {
    fn from(e: io::Error) -> Self {
        InstallError::Io(e)
    }
}

/// Git blob id (hex) of the file at `path`.
pub fn git_blob_sha1(path: &Path) -> io::Result<(String, u64)> {
    let size = fs::metadata(path)?.len();
    let mut h = Sha1::new();
    h.update(format!("blob {size}\0").as_bytes());
    let mut r = BufReader::with_capacity(1 << 20, File::open(path)?);
    let mut buf = vec![0u8; 1 << 20];
    loop {
        let n = r.read(&mut buf)?;
        if n == 0 {
            break;
        }
        h.update(&buf[..n]);
    }
    let hex = h.finalize().iter().map(|b| format!("{b:02x}")).collect();
    Ok((hex, size))
}

/// Checks `gz` against `expected_sha1` / `expected_size` (when non-empty / non-zero), decompresses it into `out`
/// and moves the result into place atomically. `gz` is left for the caller to delete. A file without the `.gz`
/// extension is only verified and moved.
pub fn install(gz: &Path, out: &Path, expected_sha1: &str, expected_size: u64) -> Result<(), InstallError> {
    let (actual, size) = git_blob_sha1(gz)?;
    if expected_size != 0 && size != expected_size {
        return Err(InstallError::Size { expected: expected_size, actual: size });
    }
    if !expected_sha1.is_empty() && !actual.eq_ignore_ascii_case(expected_sha1) {
        return Err(InstallError::Hash { expected: expected_sha1.to_owned(), actual });
    }
    if gz.extension().is_none_or(|e| e != "gz") {
        // stored uncompressed (tinylid.wasm): verified, just move it into place
        fs::rename(gz, out)?;
        return Ok(());
    }
    let tmp = out.with_extension("tmp");
    {
        let mut dec = flate2::read::GzDecoder::new(BufReader::with_capacity(1 << 20, File::open(gz)?));
        let mut w = BufWriter::with_capacity(1 << 20, File::create(&tmp)?);
        io::copy(&mut dec, &mut w)?;
        w.flush()?;
        w.into_inner().map_err(|e| e.into_error())?.sync_all()?;
    }
    fs::rename(&tmp, out)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn blob_id_matches_git() {
        let dir = std::env::temp_dir().join("volla-install-test");
        fs::create_dir_all(&dir).unwrap();
        let p = dir.join("hello.txt");
        fs::write(&p, b"hello\n").unwrap();
        // `git hash-object hello.txt`
        assert_eq!(git_blob_sha1(&p).unwrap().0, "ce013625030ba8dba906f756967f9e9ca394464a");
    }

    #[test]
    fn install_round_trip() {
        let dir = std::env::temp_dir().join("volla-install-test2");
        fs::create_dir_all(&dir).unwrap();
        let gz = dir.join("m.gz");
        let mut e = flate2::write::GzEncoder::new(File::create(&gz).unwrap(), flate2::Compression::fast());
        e.write_all(b"model bytes").unwrap();
        e.finish().unwrap();
        let (sha, size) = git_blob_sha1(&gz).unwrap();
        let out = dir.join("m.bin");
        install(&gz, &out, &sha, size).unwrap();
        assert_eq!(fs::read(&out).unwrap(), b"model bytes");
        assert!(matches!(install(&gz, &out, "00", 0), Err(InstallError::Hash { .. })));
    }
}
