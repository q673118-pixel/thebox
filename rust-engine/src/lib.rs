//! Native simulation core for TheBox.
//!
//! Rust owns the world storage and simulation step. Android/Kotlin owns UI,
//! lifecycle and file-picker integration. The handle table serializes native
//! access and prevents aliasing mutable references across JNI calls.

use jni::objects::JObject;
use jni::sys::{jint, jintArray as RawIntArray, jlong};
use jni::JNIEnv;
use std::collections::HashMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Mutex, OnceLock};

const MAX_CELLS: usize = 500_000;
static NEXT_HANDLE: AtomicU64 = AtomicU64::new(1);
static WORLDS: OnceLock<Mutex<HashMap<u64, World>>> = OnceLock::new();

fn worlds() -> &'static Mutex<HashMap<u64, World>> {
    WORLDS.get_or_init(|| Mutex::new(HashMap::new()))
}

#[derive(Debug)]
struct World {
    width: usize,
    height: usize,
    ids: Vec<i32>,
    temperatures: Vec<f32>,
    ages: Vec<i32>,
    tick: u64,
}

impl World {
    fn new(width: usize, height: usize) -> Option<Self> {
        if width == 0 || height == 0 { return None; }
        let size = width.checked_mul(height)?;
        if size > MAX_CELLS { return None; }
        Some(Self {
            width, height, ids: vec![0; size],
            temperatures: vec![20.0; size], ages: vec![0; size], tick: 0,
        })
    }

    fn index(&self, x: usize, y: usize) -> Option<usize> {
        (x < self.width && y < self.height).then_some(y * self.width + x)
    }

    fn phase(id: i32) -> u8 {
        match id {
            2 | 7..=30 => 1,                 // powders
            3 | 31..=54 | 125..=140 | 179 => 2, // liquids
            4 | 88..=106 => 3,              // gases
            _ => 0,
        }
    }

    fn step(&mut self) {
        self.tick = self.tick.saturating_add(1);
        // Bottom-up traversal prevents a particle from moving more than one
        // vertical cell per tick. Alternating scan direction reduces bias.
        let left_to_right = self.tick % 2 == 0;
        for y in (0..self.height.saturating_sub(1)).rev() {
            for n in 0..self.width {
                let x = if left_to_right { n } else { self.width - 1 - n };
                let i = y * self.width + x;
                let id = self.ids[i];
                let phase = Self::phase(id);
                if phase == 0 { continue; }
                let below = i + self.width;
                let target_phase = Self::phase(self.ids[below]);
                let can_displace = self.ids[below] == 0
                    || (phase == 2 && target_phase == 1)
                    || (phase == 3 && target_phase != 0 && target_phase != 3);
                if can_displace {
                    self.swap_cells(i, below);
                    continue;
                }
                // Diagonal fall for powders and liquids; gas rises.
                let directions: [isize; 2] = if (self.tick + x as u64) % 2 == 0 { [-1, 1] } else { [1, -1] };
                let dy: isize = if phase == 3 { -1 } else { 1 };
                let ny = y as isize + dy;
                if ny < 0 || ny >= self.height as isize { continue; }
                for dx in directions {
                    let nx = x as isize + dx;
                    if nx < 0 || nx >= self.width as isize { continue; }
                    let j = ny as usize * self.width + nx as usize;
                    if self.ids[j] == 0 {
                        self.swap_cells(i, j);
                        break;
                    }
                }
                if phase == 2 && self.ids[i] == id {
                    let side_order: [isize; 2] = if (self.tick + x as u64) % 2 == 0 { [-1, 1] } else { [1, -1] };
                    for dx in side_order {
                        let nx = x as isize + dx;
                        if nx >= 0 && nx < self.width as isize {
                            let j = y * self.width + nx as usize;
                            if self.ids[j] == 0 { self.swap_cells(i, j); break; }
                        }
                    }
                }
            }
        }
        for age in &mut self.ages {
            if *age < i32::MAX { *age += 1; }
        }
    }

    fn swap_cells(&mut self, a: usize, b: usize) {
        self.ids.swap(a, b);
        self.temperatures.swap(a, b);
        self.ages.swap(a, b);
    }
}

fn key(handle: jlong) -> Option<u64> {
    if handle <= 0 { None } else { Some(handle as u64) }
}

#[no_mangle]
pub extern "system" fn Java_dev_thebox_RustEngine_nativeCreateWorld(
    _env: JNIEnv, _object: JObject, width: jint, height: jint,
) -> jlong {
    let Some(world) = (if width > 0 && height > 0 { World::new(width as usize, height as usize) } else { None }) else { return 0; };
    let handle = NEXT_HANDLE.fetch_add(1, Ordering::Relaxed);
    if handle == 0 { return 0; }
    match worlds().lock() {
        Ok(mut map) => { map.insert(handle, world); handle as jlong }
        Err(_) => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_thebox_RustEngine_nativeDestroyWorld(
    _env: JNIEnv, _object: JObject, handle: jlong,
) {
    if let Some(id) = key(handle) {
        if let Ok(mut map) = worlds().lock() { map.remove(&id); }
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_thebox_RustEngine_nativeSetCell(
    _env: JNIEnv, _object: JObject, handle: jlong,
    x: jint, y: jint, material_id: jint, temperature: f32,
) -> jint {
    if x < 0 || y < 0 || material_id < 0 || !temperature.is_finite() { return 0; }
    let Some(id) = key(handle) else { return 0; };
    let Ok(mut map) = worlds().lock() else { return 0; };
    let Some(world) = map.get_mut(&id) else { return 0; };
    let Some(i) = world.index(x as usize, y as usize) else { return 0; };
    world.ids[i] = material_id;
    world.temperatures[i] = temperature;
    world.ages[i] = 0;
    1
}

#[no_mangle]
pub extern "system" fn Java_dev_thebox_RustEngine_nativeStep(
    _env: JNIEnv, _object: JObject, handle: jlong,
) -> jlong {
    let Some(id) = key(handle) else { return -1; };
    let Ok(mut map) = worlds().lock() else { return -1; };
    let Some(world) = map.get_mut(&id) else { return -1; };
    world.step();
    world.tick as jlong
}

#[no_mangle]
pub extern "system" fn Java_dev_thebox_RustEngine_nativeSnapshotIds(
    mut env: JNIEnv, _object: JObject, handle: jlong,
) -> RawIntArray {
    let Some(id) = key(handle) else { return std::ptr::null_mut(); };
    let Ok(map) = worlds().lock() else { return std::ptr::null_mut(); };
    let Some(world) = map.get(&id) else { return std::ptr::null_mut(); };
    let Ok(array) = env.new_int_array(world.ids.len() as jint) else { return std::ptr::null_mut(); };
    if env.set_int_array_region(&array, 0, &world.ids).is_err() { return std::ptr::null_mut(); }
    array.into_raw()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_invalid_and_oversized_dimensions() {
        assert!(World::new(0, 10).is_none());
        assert!(World::new(4096, 4096).is_none());
        assert_eq!(World::new(25, 50).unwrap().ids.len(), 1250);
    }

    #[test]
    fn powder_falls_and_ages() {
        let mut w = World::new(4, 4).unwrap();
        w.ids[1] = 2;
        w.step();
        assert_eq!(w.ids[5], 2);
        assert_eq!(w.ages[5], 1);
    }

    #[test]
    fn liquid_can_displace_powder() {
        let mut w = World::new(2, 3).unwrap();
        w.ids[2] = 2;
        w.ids[0] = 3;
        w.step();
        assert_eq!(w.ids[2], 3);
        assert_eq!(w.ids[4], 2);
    }

    #[test]
    fn invalid_handles_and_coordinates_are_rejected() {
        assert!(key(0).is_none());
        let w = World::new(3, 2).unwrap();
        assert_eq!(w.index(2, 1), Some(5));
        assert_eq!(w.index(3, 1), None);
    }
}
