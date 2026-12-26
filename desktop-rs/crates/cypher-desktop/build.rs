fn main() {
    #[cfg(windows)]
    {
        let ico = std::path::Path::new("../../../desktop/packaging/cypher.ico");
        if ico.is_file() {
            let mut res = winres::WindowsResource::new();
            res.set_icon(ico.to_string_lossy().as_ref());
            res.set("ProductName", "Cypher Music Desktop");
            res.set("FileDescription", "Cypher Music Desktop (Rust Native)");
            let _ = res.compile();
        }
    }
}
