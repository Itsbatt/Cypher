use crate::ui::theme::CoverPalette;
use iced::mouse;
use iced::widget::shader::{self, wgpu, Viewport};
use iced::{Rectangle, Renderer};

const LIQUID_WGSL: &str = r#"
struct Uniforms {
    resolution: vec2<f32>,
    time: f32,
    glow: f32,
    color1: vec4<f32>,
    color2: vec4<f32>,
    color3: vec4<f32>,
};

@group(0) @binding(0)
var<uniform> u: Uniforms;

struct VertexOutput {
    @builtin(position) position: vec4<f32>,
    @location(0) uv: vec2<f32>,
};

@vertex
fn vs_main(@builtin(vertex_index) idx: u32) -> VertexOutput {
    var pos = array<vec2<f32>, 3>(
        vec2<f32>(-1.0, -3.0),
        vec2<f32>(-1.0,  1.0),
        vec2<f32>( 3.0,  1.0)
    );
    var out: VertexOutput;
    let p = pos[idx];
    out.position = vec4<f32>(p, 0.0, 1.0);
    out.uv = p * 0.5 + vec2<f32>(0.5, 0.5);
    return out;
}

@fragment
fn fs_main(in: VertexOutput) -> @location(0) vec4<f32> {
    let uv = in.uv;
    let t = u.time * 0.28;

    let c1_pos = vec2<f32>(0.25 + 0.18 * sin(t * 0.9), 0.30 + 0.16 * cos(t * 0.7));
    let c2_pos = vec2<f32>(0.78 + 0.15 * cos(t * 0.6), 0.65 + 0.18 * sin(t * 0.8));
    let c3_pos = vec2<f32>(0.50 + 0.20 * sin(t * 0.5 + 1.4), 0.82 + 0.12 * cos(t * 0.9));

    let d1 = exp(-3.4 * distance(uv, c1_pos));
    let d2 = exp(-3.0 * distance(uv, c2_pos));
    let d3 = exp(-2.8 * distance(uv, c3_pos));

    let base = u.color3.rgb * 0.65;
    let mixed = base
        + u.color1.rgb * (d1 * 0.52 * u.glow)
        + u.color2.rgb * (d2 * 0.60 * u.glow)
        + u.color1.rgb * (d3 * 0.25 * u.glow);

    return vec4<f32>(clamp(mixed, vec3<f32>(0.0), vec3<f32>(1.0)), 1.0);
}
"#;

#[repr(C)]
#[derive(Debug, Clone, Copy, bytemuck::Pod, bytemuck::Zeroable)]
struct Uniforms {
    resolution: [f32; 2],
    time: f32,
    glow: f32,
    color1: [f32; 4],
    color2: [f32; 4],
    color3: [f32; 4],
}

#[derive(Debug, Clone)]
pub struct LiquidBackground {
    pub time: f32,
    pub glow: f32,
    pub cover: CoverPalette,
}

#[derive(Debug, Clone)]
pub struct LiquidPrimitive {
    uniforms: Uniforms,
}

struct LiquidPipeline {
    pipeline: wgpu::RenderPipeline,
    uniform_buffer: wgpu::Buffer,
    bind_group: wgpu::BindGroup,
}

impl LiquidPipeline {
    fn new(device: &wgpu::Device, format: wgpu::TextureFormat) -> Self {
        let module = device.create_shader_module(wgpu::ShaderModuleDescriptor {
            label: Some("cypher-liquid-wgsl"),
            source: wgpu::ShaderSource::Wgsl(LIQUID_WGSL.into()),
        });

        let uniform_buffer = device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("cypher-liquid-uniforms"),
            size: std::mem::size_of::<Uniforms>() as u64,
            usage: wgpu::BufferUsages::UNIFORM | wgpu::BufferUsages::COPY_DST,
            mapped_at_creation: false,
        });

        let bind_group_layout = device.create_bind_group_layout(&wgpu::BindGroupLayoutDescriptor {
            label: Some("cypher-liquid-bgl"),
            entries: &[wgpu::BindGroupLayoutEntry {
                binding: 0,
                visibility: wgpu::ShaderStages::FRAGMENT,
                ty: wgpu::BindingType::Buffer {
                    ty: wgpu::BufferBindingType::Uniform,
                    has_dynamic_offset: false,
                    min_binding_size: None,
                },
                count: None,
            }],
        });

        let bind_group = device.create_bind_group(&wgpu::BindGroupDescriptor {
            label: Some("cypher-liquid-bg"),
            layout: &bind_group_layout,
            entries: &[wgpu::BindGroupEntry {
                binding: 0,
                resource: uniform_buffer.as_entire_binding(),
            }],
        });

        let layout = device.create_pipeline_layout(&wgpu::PipelineLayoutDescriptor {
            label: Some("cypher-liquid-layout"),
            bind_group_layouts: &[&bind_group_layout],
            push_constant_ranges: &[],
        });

        let pipeline = device.create_render_pipeline(&wgpu::RenderPipelineDescriptor {
            label: Some("cypher-liquid-pipeline"),
            layout: Some(&layout),
            vertex: wgpu::VertexState {
                module: &module,
                entry_point: "vs_main",
                buffers: &[],
            },
            primitive: wgpu::PrimitiveState::default(),
            depth_stencil: None,
            multisample: wgpu::MultisampleState::default(),
            fragment: Some(wgpu::FragmentState {
                module: &module,
                entry_point: "fs_main",
                targets: &[Some(wgpu::ColorTargetState {
                    format,
                    blend: Some(wgpu::BlendState::REPLACE),
                    write_mask: wgpu::ColorWrites::ALL,
                })],
            }),
            multiview: None,
        });

        Self {
            pipeline,
            uniform_buffer,
            bind_group,
        }
    }
}

impl shader::Primitive for LiquidPrimitive {
    fn prepare(
        &self,
        device: &wgpu::Device,
        queue: &wgpu::Queue,
        format: wgpu::TextureFormat,
        storage: &mut shader::Storage,
        _bounds: &Rectangle,
        _viewport: &Viewport,
    ) {
        if !storage.has::<LiquidPipeline>() {
            storage.store(LiquidPipeline::new(device, format));
        }
        if let Some(pipeline) = storage.get::<LiquidPipeline>() {
            queue.write_buffer(&pipeline.uniform_buffer, 0, bytemuck::bytes_of(&self.uniforms));
        }
    }

    fn render(
        &self,
        encoder: &mut wgpu::CommandEncoder,
        storage: &shader::Storage,
        target: &wgpu::TextureView,
        clip_bounds: &Rectangle<u32>,
    ) {
        let Some(pipeline) = storage.get::<LiquidPipeline>() else {
            return;
        };
        let mut pass = encoder.begin_render_pass(&wgpu::RenderPassDescriptor {
            label: Some("cypher-liquid-pass"),
            color_attachments: &[Some(wgpu::RenderPassColorAttachment {
                view: target,
                resolve_target: None,
                ops: wgpu::Operations {
                    load: wgpu::LoadOp::Load,
                    store: wgpu::StoreOp::Store,
                },
            })],
            depth_stencil_attachment: None,
            timestamp_writes: None,
            occlusion_query_set: None,
        });
        pass.set_scissor_rect(
            clip_bounds.x,
            clip_bounds.y,
            clip_bounds.width,
            clip_bounds.height,
        );
        pass.set_pipeline(&pipeline.pipeline);
        pass.set_bind_group(0, &pipeline.bind_group, &[]);
        pass.draw(0..3, 0..1);
    }
}

impl<M> shader::Program<M> for LiquidBackground {
    type State = ();
    type Primitive = LiquidPrimitive;

    fn draw(
        &self,
        _state: &Self::State,
        _cursor: mouse::Cursor,
        bounds: Rectangle,
    ) -> Self::Primitive {
        LiquidPrimitive {
            uniforms: Uniforms {
                resolution: [bounds.width.max(1.0), bounds.height.max(1.0)],
                time: self.time,
                glow: self.glow,
                color1: self.cover.primary,
                color2: self.cover.secondary,
                color3: self.cover.tertiary,
            },
        }
    }
}

pub fn liquid_view<'a, M: 'a>(bg: LiquidBackground) -> iced::Element<'a, M, iced::Theme, Renderer> {
    iced::widget::shader(bg)
        .width(iced::Length::Fill)
        .height(iced::Length::Fill)
        .into()
}
