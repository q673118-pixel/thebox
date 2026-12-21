//! Native simulation core for TheBox.
//!
//! This first migration slice establishes the owned world representation and
//! JNI boundary. Physics and rendering are intentionally migrated in later
//! steps; Kotlin remains the UI and lifecycle owner.

use jni::objects::{JClass, JObject, jintArray};
use jni::sys::{jint, jintArray as RawIntArray, jlong};
use jni::JNIEnv;

const MAX_CELLS: usize = 500_000;

#[derive(Debug)]
pub struct World {
    width: usize,
    height: usize,
    material_ids: Vec<i32>,
    temperatures: Vec<f32>,
    ages: Vec<i32>,
    tick: u64,
}

impl World {
    fn new(width: usize, height: usize) -> Option<Self> {
        if width == 0 || height == 0 {
            return None;
        }
        let size = width.checked_mul(height)?;
        if size > MAX_CELLS {
            return None;
        }
        Some(Self {
            width,
            height,
            material_ids: vec![0; size],
            temperatures: vec![20.0; size],
            ages: vec![0; size],
            tick: 0,
        })
    }

    fn index(&self, x: usize, y: usize) -> Option<usize> {
        (x < self.width && y < self.height).then_some(y * self.width + x)
    }
}

fn world_mut(handle: jlong) -> Option<&'static mut World> {
    if handle == 0 {
        return None;
    }
    // Handles are created from Box::into_raw and must be destroyed exactly once.
    // Kotlin serializes access to a handle and never uses it after destroy.
    unsafe { (handle as *mut World).as_mut() }
}

#[no_mangle]
pub extern "system" fn Java_dev_thebox_RustEngine_nativeCreateWorld(
    _env: JNIEnv,
    _object: JObject,
    width: jint,
    height: jint,
) -> jlong {
    if width <= 0 || height <= 0 {
        return 0;
    }
    match World::new(width as usize, height as usize) {
        Some(world) => Box::into_raw(Box::new(world)) as jlong,
        None => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_thebox_RustEngine_nativeDestroyWorld(
    _env: JNIEnv,
    _object: JObject,
    handle: jlong,
) {
    if handle != 0 {
        // The Kotlin wrapper guarantees one destroy call per live handle.
        unsafe { drop(Box::from_raw(handle as *mut World)); }
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_thebox_RustEngine_nativeSetCell(
    _env: JNIEnv,
    _object: JObject,
    handle: jlong,
    x: jint,
    y: jint,
    material_id: jint,
    temperature: f32,
) -> jint {
    if material_id < 0 || !temperature.is_finite() || x < 0 || y < 0 {
        return 0;
    }
    let Some(world) = world_mut(handle) else { return 0; };
    let Some(index) = world.index(x as usize, y as usize) else { return 0; };
    world.material_ids[index] = material_id;
    world.temperatures[index] = temperature;
    world.ages[index] = 0;
    1
}

#[no_mangle]
pub extern "system" fn Java_dev_thebox_RustEngine_nativeStep(
    _env: JNIEnv,
    _object: JObject,
    handle: jlong,
) -> jlong {
    let Some(world) = world_mut(handle) else { return -1; };
    world.tick = world.tick.saturating_add(1);
    world.tick as jlong
}

#[no_mangle]
pub extern "system" fn Java_dev_thebox_RustEngine_nativeSnapshotIds(
    mut env: JNIEnv,
    _object: JObject,
    handle: jlong,
) -> RawIntArray {
    let Some(world) = world_mut(handle) else { return std::ptr::null_mut(); };
    let Ok(array) = env.new_int_array(world.material_ids.len() as jint) else {
        return std::ptr::null_mut();
    };
    if env.set_int_array_region(&array, 0, &world.material_ids).is_err() {
        return std::ptr::null_mut();
    }
    array.into_raw()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn world_allocates_compatible_cell_arrays() {
        let world = World::new(25, 50).unwrap();
        assert_eq!(world.material_ids.len(), 1_250);
        assert_eq!(world.temperatures[0], 20.0);
        assert_eq!(world.ages[0], 0);
    }

    #[test]
    fn world_rejects_invalid_or_oversized_dimensions() {
        assert!(World::new(0, 10).is_none());
        assert!(World::new(4096, 4096).is_none());
        assert!(World::new(100, 100).is_some());
    }

    #[test]
    fn coordinates_are_checked() {
        let world = World::new(3, 2).unwrap();
        assert_eq!(world.index(2, 1), Some(5));
        assert_eq!(world.index(3, 1), None);
        assert_eq!(world.index(0, 2), None);
    }
}
